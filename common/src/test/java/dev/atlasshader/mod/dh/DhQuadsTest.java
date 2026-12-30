package dev.atlasshader.mod.dh;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

/** The packed records give back what the vertex shaders read; the decoder here follows GlslTranspiler.DH_PULL. */
class DhQuadsTest {
	private static final int[] ENDS = {0x0451, 0x1540, 0x1320, 0x0231, 0x2640, 0x0462};
	private static final int[] MICRO = {0x33131131, 0x31111333, 0x0d05070f, 0x0f07050d, 0x34141c3c, 0x3c1c1434};

	/** What the shaders get from a vertex: position in 1/256, meta, colour, material, normal source. */
	private static String seen(int x, int y, int z, int meta, int color, int material, int normal) {
		return x + " " + y + " " + z + " " + meta + " " + color + " " + material + " " + normal;
	}

	private static String original(ByteBuffer b, int at) {
		boolean signed = (b.get(at + 19) & 1) != 0;
		int[] p = new int[3];
		for (int a = 0; a < 3; a++) {
			int v = b.getShort(at + a * 2) & 0xFFFF;
			p[a] = (signed && v > 32767 ? v - 65536 : v) * 256 + (b.get(at + 16 + a) & 0xFF);
		}
		int meta = b.getShort(at + 6) & 0xFFFF;
		int normal = signed && meta >> 8 == 0 ? 0x10000 | b.getShort(at + 22) & 0xFFFF : Math.min(b.get(at + 13) & 0xFF, 5);
		return seen(p[0], p[1], p[2], meta, b.getInt(at + 8), b.get(at + 12) & 0xFF, normal);
	}

	private static String packed(ByteBuffer b, DhQuads q, int kind, int quad, int v) {
		int at = q.offsets[kind] + quad * (kind == 0 ? 16 : kind == 1 ? 32 : 96);
		if (kind == DhQuads.RAW) return original(b, at + v * 24);
		int[] r = new int[8];
		for (int i = 0; i < (kind == 0 ? 4 : 8); i++) r[i] = b.getInt(at + i * 4);
		int light = r[1] >> 16 & 255;
		if (r[1] < 0) {
			int[] p = {r[0] << 8 >> 8, r[4] << 8 >> 8, r[5] << 8 >> 8}, e1 = {(short) r[2], r[2] >> 16, (short) r[1]}, e3 = {(short) r[6], r[6] >> 16, (short) r[7]};
			for (int a = 0; a < 3; a++) p[a] += (v == 1 || v == 2 ? e1[a] : 0) + (v >= 2 ? e3[a] : 0);
			return seen(p[0], p[1], p[2], light, r[3], r[0] >>> 24, 0x10000 | r[7] >>> 16);
		}
		int face = r[1] >> 24 & 7, end = ENDS[face] >> v * 4, a = r[2] & 4095, c = r[2] >> 12 & 4095;
		int[] size = face < 2 ? new int[] {a, 0, c} : face < 4 ? new int[] {a, c, 0} : new int[] {0, a, c};
		int m = (kind == 1 ? r[5] : MICRO[face]) >> v * 8 & 255;
		return seen(((r[0] & 0xFFFF) + size[0] * (end & 1)) * 256, ((r[0] >>> 16) + size[1] * (end >> 1 & 1)) * 256,
				((r[1] & 0xFFFF) + size[2] * (end >> 2 & 1)) * 256, light | m << 8, kind == 1 && (r[6] >> v & 1) != 0 ? r[4] : r[3], r[2] >>> 24, face);
	}

	private static long[] check(ByteBuffer in, int vertices) {
		DhQuads q = DhQuads.pack(in, vertices);
		if (q == null) return null;
		var expected = new ArrayList<String>();
		for (int i = 0; i < vertices; i += 4) {
			var s = new StringBuilder();
			for (int v = 0; v < 4; v++) s.append(original(in, (i + v) * 24)).append('|');
			expected.add(s.toString());
		}
		var got = new ArrayList<String>();
		ByteBuffer data = q.data.duplicate().order(ByteOrder.nativeOrder());
		long[] counts = new long[4];
		for (int kind = 0; kind < 3; kind++) for (var g : q.groups[kind]) for (int i = 0; i < g.count(); i++) {
			var s = new StringBuilder();
			for (int v = 0; v < 4; v++) s.append(packed(data, q, kind, g.first() + i, v)).append('|');
			got.add(s.toString());
			counts[kind]++;
		}
		counts[3] = data.remaining();
		q.free();
		expected.sort(null);
		got.sort(null);
		assertEquals(expected, got);
		return counts;
	}

	private static void vertex(ByteBuffer b, int x, int y, int z, int meta, int color, int material, int face, int flags, int normal) {
		b.putShort((short) x).putShort((short) y).putShort((short) z).putShort((short) meta).putInt(color).put((byte) material).put((byte) face)
				.putShort((short) 0).put(new byte[3]).put((byte) flags).putShort((short) 0).putShort((short) normal);
	}

	@Test
	void everyKindComesBack() {
		ByteBuffer b = MemoryUtil.memAlloc(4 * 24 * 9);
		for (int face = 0; face < 6; face++) for (int v = 0; v < 4; v++) { // a face of each direction
			int end = ENDS[face] >> v * 4;
			vertex(b, 40000 + (end & 1) * 7, 300 + (end >> 1 & 1) * 4000, 9 + (end >> 2 & 1) * 3, 0xF3 | (MICRO[face] >> v * 8 & 255) << 8, 0xFF112233, 2, face, 0, 0);
		}
		for (int v = 0; v < 4; v++) // two colours
			vertex(b, (ENDS[2] >> v * 4 & 1) * 5, (ENDS[2] >> v * 4 + 1 & 1) * 5, 8, 0x21 | (MICRO[2] >> v * 8 & 255) << 8, v < 2 ? 0xFF000001 : 0xFF000002, 5, 2, 1, 0);
		for (int v = 0; v < 4; v++) vertex(b, v == 1 || v == 2 ? 4 : -3, v >= 2 ? 9 : 8, v >= 2 ? -5 : 5, 0x21, 0xFF445566, 5, 1, 1, 0xA0B0); // a model's
		for (int v = 0; v < 4; v++) vertex(b, v * v, v, 7, 0x100, 0xFF445566, 5, 1, 0, 0); // none of these
		b.flip();
		assertArrayEquals(new long[] {6, 2, 1, 6 * 16 + 2 * 32 + 96}, check(b, 36));
		b.put(11, (byte) 100);
		assertNull(DhQuads.pack(b, 36), "see-through");
		MemoryUtil.memFree(b);
	}

	/** {@code -Datlasshader.test.dhDump=<dir>}: buffers of a real world. */
	@Test
	void realBuffers() throws Exception {
		String dir = System.getProperty("atlasshader.test.dhDump", System.getenv("ATLASSHADER_DH_DUMP"));
		org.junit.jupiter.api.Assumptions.assumeTrue(dir != null);
		long[] sum = new long[4];
		long before = 0, skipped = 0, nanos = 0;
		try (var files = Files.list(Path.of(dir))) {
			int n = 0;
			for (Path f : files.sorted().toList()) {
				if (n++ % 10 != 0) continue;
				String name = f.getFileName().toString();
				int count = Integer.parseInt(name.substring(name.indexOf('-') + 1, name.length() - 4));
				byte[] bytes = Files.readAllBytes(f);
				ByteBuffer b = MemoryUtil.memAlloc(bytes.length).put(bytes).flip();
				long t = System.nanoTime();
				DhQuads p = DhQuads.pack(b, count);
				nanos += System.nanoTime() - t;
				if (p != null) p.free();
				long[] c = check(b, count);
				MemoryUtil.memFree(b);
				if (c == null) skipped += bytes.length;
				else {
					for (int i = 0; i < 4; i++) sum[i] += c[i];
					before += bytes.length;
				}
			}
		}
		System.out.println("DHQUADS " + Arrays.toString(sum) + " from " + before + " B, unpacked " + skipped + " B, " + nanos / 1e6 + " ms");
	}
}
