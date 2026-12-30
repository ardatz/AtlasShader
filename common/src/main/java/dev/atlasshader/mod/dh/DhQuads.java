package dev.atlasshader.mod.dh;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * Packs DH's quads (4 vertices of 24 B) without losing anything the shaders read. Nearly all are block faces, which take
 * 16 B; two-coloured faces and block model quads take 32 B, and whatever fits neither keeps its 96 B. The "dh_pull" vertex
 * shaders (GlslTranspiler.DH_PULL) rebuild the vertices, bit for bit. The records of each kind are grouped by the direction
 * they face, so the renderer can leave out groups that face away.
 */
final class DhQuads {
	/** Record kinds, in buffer order. */
	static final int RECT = 0, WIDE = 1, RAW = 2;
	private static final int[] QUAD_BYTES = {16, 32, 96};
	/** Direction group of quads that are seen from both sides or whose direction is not known. */
	static final int ANY = 6;
	/** Buffer order of the direction groups: those usually seen together are neighbours and go into one draw. */
	private static final int[] ORDER = {0, 2, 4, 1, 5, 3, ANY};
	private static final int[] AXIS = {1, 1, 2, 2, 0, 0};
	/** GlslTranspiler.DH_PULL has the same tables. */
	private static final int[] ENDS = {0x0451, 0x1540, 0x1320, 0x0231, 0x2640, 0x0462};
	private static final int[] MICRO = {0x33131131, 0x31111333, 0x0d05070f, 0x0f07050d, 0x34141c3c, 0x3c1c1434};

	/** Quads {@code first..first+count} of a kind; {@code low..high} is where their planes lie on the axis they face. */
	record Group(int direction, int first, int count, int low, int high) {}

	final Group[][] groups = new Group[3][];
	/** Where each kind starts in {@link #data}. */
	final int[] offsets = new int[3];
	/** The records; {@link #free} them. */
	final ByteBuffer data;
	final float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE}, max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};

	/** Null for buffers with see-through quads: those are blended, so their order counts. */
	static @Nullable DhQuads pack(ByteBuffer in, int vertexCount) {
		int quads = vertexCount / 4;
		if (quads == 0 || in.remaining() != vertexCount * 24 || !in.isDirect() || in.order() != ByteOrder.LITTLE_ENDIAN && ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) return null;
		long at = MemoryUtil.memAddress(in);
		for (int v = 0; v < vertexCount; v++) if (MemoryUtil.memGetByte(at + v * 24L + 11) != -1) return null;
		return new DhQuads(at, quads);
	}

	private DhQuads(long in, int quads) {
		byte[] slots = new byte[quads]; // kind * 8 + direction
		int[] counts = new int[24], low = new int[24], high = new int[24];
		java.util.Arrays.fill(low, Integer.MAX_VALUE);
		java.util.Arrays.fill(high, Integer.MIN_VALUE);
		int[] r = new int[8];
		for (int q = 0; q < quads; q++) {
			long quad = in + q * 96L;
			int kind = record(quad, r), slot = kind * 8 + ANY;
			for (int v = 0; v < 4; v++) for (int a = 0; a < 3; a++) {
				float p = position(quad + v * 24L, a) / 256.0F;
				min[a] = Math.min(min[a], p);
				max[a] = Math.max(max[a], p);
			}
			if (kind != RAW && r[1] >= 0) {
				int face = r[1] >>> 24 & 7, axis = AXIS[face];
				slot = kind * 8 + face;
				int plane = axis == 0 ? r[0] & 0xFFFF : axis == 1 ? r[0] >>> 16 : r[1] & 0xFFFF;
				low[slot] = Math.min(low[slot], plane);
				high[slot] = Math.max(high[slot], plane);
			}
			slots[q] = (byte) slot;
			counts[slot]++;
		}
		int[] next = new int[24];
		int size = 0;
		for (int kind = 0; kind < 3; kind++) {
			offsets[kind] = size;
			int first = 0;
			var list = new java.util.ArrayList<Group>();
			for (int direction : ORDER) {
				int slot = kind * 8 + direction;
				next[slot] = first;
				if (counts[slot] != 0) list.add(new Group(direction, first, counts[slot], low[slot], high[slot]));
				first += counts[slot];
			}
			groups[kind] = list.toArray(Group[]::new);
			size += first * QUAD_BYTES[kind];
		}
		data = MemoryUtil.memAlloc(size);
		long out = MemoryUtil.memAddress(data);
		for (int q = 0; q < quads; q++) {
			int slot = slots[q], kind = slot >> 3;
			long to = out + offsets[kind] + (long) next[slot]++ * QUAD_BYTES[kind];
			if (kind == RAW) {
				MemoryUtil.memCopy(in + q * 96L, to, 96);
				continue;
			}
			record(in + q * 96L, r);
			for (int i = 0; i < QUAD_BYTES[kind] / 4; i++) MemoryUtil.memPutInt(to + i * 4L, r[i]);
		}
	}

	void free() {
		MemoryUtil.memFree(data);
	}

	/** A coordinate as the vertex shader reads it, without the micro offset, in 1/256 blocks. */
	private static int position(long vertex, int axis) {
		int p = MemoryUtil.memGetShort(vertex + axis * 2L) & 0xFFFF;
		if ((MemoryUtil.memGetByte(vertex + 19) & 1) != 0 && p > 32767) p -= 65536;
		return p * 256 + (MemoryUtil.memGetByte(vertex + 16 + axis) & 0xFF);
	}

	/** Writes the quad's record and returns its kind. */
	private static int record(long quad, int[] r) {
		int surface = MemoryUtil.memGetShort(quad + 12) & 0xFFFF, light = MemoryUtil.memGetByte(quad + 6) & 0xFF;
		boolean model = true, rect = (surface >> 8) < 6;
		for (int v = 0; v < 4; v++) {
			long p = quad + v * 24L;
			int meta = MemoryUtil.memGetByte(p + 7), offset = MemoryUtil.memGetInt(p + 16);
			boolean signed = (offset >>> 24 & 1) != 0;
			if ((MemoryUtil.memGetShort(p + 12) & 0xFFFF) != surface || (MemoryUtil.memGetByte(p + 6) & 0xFF) != light) return RAW;
			model &= signed && meta == 0;
			rect &= (offset & 0xFFFFFF) == 0 && !(signed && meta == 0);
			if (signed) for (int a = 0; a < 3; a++) rect &= MemoryUtil.memGetShort(p + a * 2L) >= 0;
		}
		return model ? model(quad, r, surface, light) : rect ? rect(quad, r, surface, light) : RAW;
	}

	private static int rect(long quad, int[] r, int surface, int light) {
		int face = surface >> 8, ends = ENDS[face], sizes = 0, shift = 0;
		for (int a = 0; a < 3; a++) {
			int lo = 65535, hi = 0;
			for (int v = 0; v < 4; v++) {
				int p = MemoryUtil.memGetShort(quad + v * 24L + a * 2L) & 0xFFFF;
				lo = Math.min(lo, p);
				hi = Math.max(hi, p);
			}
			if (hi - lo > (a == AXIS[face] ? 0 : 4095)) return RAW;
			for (int v = 0; v < 4; v++) {
				int p = MemoryUtil.memGetShort(quad + v * 24L + a * 2L) & 0xFFFF;
				if (p != ((ends >> (v * 4 + a) & 1) != 0 ? hi : lo)) return RAW;
			}
			if (a == 0) r[0] = lo;
			else if (a == 1) r[0] |= lo << 16;
			else r[1] = lo;
			if (a != AXIS[face]) {
				sizes |= hi - lo << shift;
				shift += 12;
			}
		}
		r[1] |= light << 16 | face << 24;
		r[2] = sizes | (surface & 0xFF) << 24;
		int color = MemoryUtil.memGetInt(quad + 8), second = color, which = 0, micro = 0;
		for (int v = 0; v < 4; v++) {
			micro |= (MemoryUtil.memGetByte(quad + v * 24L + 7) & 0xFF) << v * 8;
			int c = MemoryUtil.memGetInt(quad + v * 24L + 8);
			if (c == color) continue;
			if (second != color && c != second) return RAW;
			second = c;
			which |= 1 << v;
		}
		r[3] = color;
		r[4] = second;
		r[5] = micro;
		r[6] = which;
		r[7] = 0;
		return which == 0 && micro == MICRO[face] ? RECT : WIDE;
	}

	private static int model(long quad, int[] r, int surface, int light) {
		int color = MemoryUtil.memGetInt(quad + 8), normal = MemoryUtil.memGetShort(quad + 22) & 0xFFFF;
		int[] from = new int[3], e1 = new int[3], e3 = new int[3];
		for (int v = 1; v < 4; v++) {
			if (MemoryUtil.memGetInt(quad + v * 24L + 8) != color || (MemoryUtil.memGetShort(quad + v * 24L + 22) & 0xFFFF) != normal) return RAW;
		}
		for (int a = 0; a < 3; a++) {
			from[a] = position(quad, a);
			e1[a] = position(quad + 24, a) - from[a];
			e3[a] = position(quad + 72, a) - from[a];
			if (position(quad + 48, a) != from[a] + e1[a] + e3[a] || e1[a] != (short) e1[a] || e3[a] != (short) e3[a]) return RAW;
		}
		r[0] = from[0] & 0xFFFFFF | surface << 24;
		r[1] = e1[2] & 0xFFFF | light << 16 | 1 << 31;
		r[2] = e1[0] & 0xFFFF | e1[1] << 16;
		r[3] = color;
		r[4] = from[1] & 0xFFFFFF;
		r[5] = from[2] & 0xFFFFFF;
		r[6] = e3[0] & 0xFFFF | e3[1] << 16;
		r[7] = e3[2] & 0xFFFF | normal << 16;
		return WIDE;
	}

	/** Whether a camera at {@code x, y, z} (relative to the buffer) can be in front of the group's quads. */
	static boolean faces(Group g, double x, double y, double z) {
		return switch (g.direction()) { // a block of slack for the micro offsets and a swaying view
			case 0 -> y < g.high() + 1;
			case 1 -> y > g.low() - 1;
			case 2 -> z < g.high() + 1;
			case 3 -> z > g.low() - 1;
			case 4 -> x < g.high() + 1;
			case 5 -> x > g.low() - 1;
			default -> true;
		};
	}
}
