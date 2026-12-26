package dev.emrion.shaders.mod.dh;

import dev.emrion.shaders.mod.EmrionShadersClient;
import dev.emrion.shaders.mod.rt.RtFarGeometry;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.IdentityHashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryUtil;

/**
 * Lets DH's terrain cast the ray traced sun shadows: where no loaded chunk is traced itself, its opaque quads go into the
 * ray tracing scene ({@link RtFarGeometry}), cut at chunk borders so that a chunk can take over exactly. Render thread.
 */
final class DhShadowCasters {
	private DhShadowCasters() {}

	/** Blocks around the camera (per axis) with casters; {@code -Demberlight.dh.shadows=0} turns them off. */
	static final int REACH = Integer.getInteger("emberlight.dh.shadows", 448);
	/** Frames a chunk keeps its casters after it is loaded, until its own acceleration structure exists. */
	private static final int HANDOVER_FRAMES = 20;
	private static final int ADDS_PER_FRAME = 24;
	private static final int BUFFERS_PER_FRAME = 4;

	/** One of DH's opaque vertex buffers and where it is. */
	record Source(DhVertexBuffer buffer, int x, int y, int z) {}

	/** The quads of one buffer inside one chunk (12 floats each, x and z relative to the chunk, y to the buffer). */
	private static final class Piece {
		final int chunkX, chunkZ;
		final float[] mesh;
		Object handle;
		int loadedFrames;

		Piece(int chunkX, int chunkZ, float[] mesh) {
			this.chunkX = chunkX;
			this.chunkZ = chunkZ;
			this.mesh = mesh;
		}
	}

	private static final class Meshed {
		final Source source;
		/** The upload the pieces were cut from; null until then. */
		long[] from;
		Piece[] pieces = {};
		boolean current;

		Meshed(Source source) {
			this.source = source;
		}
	}

	private static final IdentityHashMap<DhVertexBuffer, Meshed> MESHED = new IdentityHashMap<>();
	private static Object scene;
	private static long loggedAt;

	/** The corners of an upload (24 B vertices, decoded as the vertex shader does it). */
	static long[] corners(ByteBuffer data, int count) {
		ByteBuffer in = data.duplicate().order(ByteOrder.nativeOrder());
		int start = in.position();
		count = Math.min(count, in.remaining() / 24) & ~3;
		long[] out = new long[count];
		for (int i = 0; i < count; i++) {
			int at = start + i * 24;
			boolean signed = (in.get(at + 19) & 1) != 0;
			float[] p = new float[3];
			for (int a = 0; a < 3; a++) {
				int v = in.getShort(at + a * 2) & 0xFFFF;
				if (signed && v > 32767) v -= 65536;
				p[a] = v + (in.get(at + 16 + a) & 0xFF) / 256.0F;
			}
			out[i] = pack(p[0], p[1], p[2]);
		}
		return out;
	}

	/** Three coordinates in sixteenths of a block, 21 bits each. */
	static long pack(float x, float y, float z) {
		return (Math.round(x * 16) & 0x1FFFFFL) | (Math.round(y * 16) & 0x1FFFFFL) << 21 | (Math.round(z * 16) & 0x1FFFFFL) << 42;
	}

	private static float unpack(long packed, int axis) {
		return (packed << (43 - 21 * axis) >> 43) / 16.0F;
	}

	/** The buffers DH shows around the camera now. */
	static void found(List<Source> sources) {
		if (REACH <= 0) return;
		for (var m : MESHED.values()) m.current = false;
		for (var source : sources) {
			var m = MESHED.get(source.buffer());
			if (m == null || m.source.x() != source.x() || m.source.y() != source.y() || m.source.z() != source.z()) {
				if (m != null) drop(m);
				MESHED.put(source.buffer(), m = new Meshed(source));
			}
			m.current = true;
		}
	}

	static void tick() {
		Object now = RtFarGeometry.scene();
		if (now != scene) { // handles died with the old scene
			for (var m : MESHED.values()) for (var piece : m.pieces) piece.handle = null;
			scene = now;
		}
		var mc = Minecraft.getInstance();
		if (now == null || mc.level == null) return;
		var camera = mc.gameRenderer.mainCamera().position();
		double range = RtFarGeometry.loadedRange();
		double drawn = mc.options.getEffectiveRenderDistance() * 16;
		double traced = range <= 0 ? drawn : Math.min(range, drawn);
		int adds = 0, cut = 0, casters = 0;
		boolean complete = true;
		for (var m : MESHED.values()) {
			if (!m.current) continue;
			long[] corners = m.source.buffer().corners;
			if (corners != null && corners != m.from) {
				if (cut < BUFFERS_PER_FRAME) {
					drop(m);
					m.pieces = cut(m.source, corners);
					m.from = corners;
					cut++;
				} else complete = false;
			}
			for (var piece : m.pieces) {
				double distance = Math.max(Math.abs(piece.chunkX * 16 + 8 - camera.x), Math.abs(piece.chunkZ * 16 + 8 - camera.z));
				boolean loaded = distance <= traced && mc.level.getChunkSource().hasChunk(piece.chunkX, piece.chunkZ);
				if (distance > REACH) {
					remove(piece);
				} else if (loaded) {
					if (piece.handle != null && ++piece.loadedFrames > HANDOVER_FRAMES) remove(piece);
				} else {
					piece.loadedFrames = 0;
					if (piece.handle == null) {
						if (adds < ADDS_PER_FRAME) {
							piece.handle = add(m.source, piece);
							adds++;
						} else complete = false;
					}
				}
				if (piece.handle != null) casters++;
			}
		}
		// replaced detail levels stay until their successors are all in, so shadows do not blink
		if (complete && adds == 0) {
			for (var it = MESHED.values().iterator(); it.hasNext(); ) {
				var m = it.next();
				if (m.current) continue;
				drop(m);
				it.remove();
			}
		}
		if (casters != 0 && System.nanoTime() - loggedAt > 15_000_000_000L) {
			loggedAt = System.nanoTime();
			EmrionShadersClient.LOG.info("Distant Horizons shadow casters: {} pieces from {} buffers", casters, MESHED.size());
		}
	}

	/** Splits a buffer's quads by the chunks they cover, leaving out what is out of reach. */
	private static Piece[] cut(Source source, long[] corners) {
		var camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
		int minX = (int) Math.floor((camera.x - REACH - 64) / 16), maxX = (int) Math.floor((camera.x + REACH + 64) / 16);
		int minZ = (int) Math.floor((camera.z - REACH - 64) / 16), maxZ = (int) Math.floor((camera.z + REACH + 64) / 16);
		var chunks = new Long2ObjectOpenHashMap<FloatArrayList>();
		float[] x = new float[4], y = new float[4], z = new float[4];
		for (int q = 0; q + 3 < corners.length; q += 4) {
			for (int i = 0; i < 4; i++) {
				x[i] = unpack(corners[q + i], 0) + source.x();
				y[i] = unpack(corners[q + i], 1);
				z[i] = unpack(corners[q + i], 2) + source.z();
			}
			float lowX = Math.min(Math.min(x[0], x[1]), Math.min(x[2], x[3])), highX = Math.max(Math.max(x[0], x[1]), Math.max(x[2], x[3]));
			float lowZ = Math.min(Math.min(z[0], z[1]), Math.min(z[2], z[3])), highZ = Math.max(Math.max(z[0], z[1]), Math.max(z[2], z[3]));
			int x0 = (int) Math.floor(lowX / 16), x1 = Math.max(x0, (int) Math.ceil(highX / 16) - 1);
			int z0 = (int) Math.floor(lowZ / 16), z1 = Math.max(z0, (int) Math.ceil(highZ / 16) - 1);
			for (int cx = Math.max(x0, minX); cx <= Math.min(x1, maxX); cx++) {
				for (int cz = Math.max(z0, minZ); cz <= Math.min(z1, maxZ); cz++) {
					var out = chunks.computeIfAbsent(((long) cx << 32) | (cz & 0xFFFFFFFFL), k -> new FloatArrayList());
					for (int i = 0; i < 4; i++) {
						out.add(Math.clamp(x[i] - cx * 16, 0.0F, 16.0F));
						out.add(y[i]);
						out.add(Math.clamp(z[i] - cz * 16, 0.0F, 16.0F));
					}
				}
			}
		}
		Piece[] pieces = new Piece[chunks.size()];
		int i = 0;
		for (var e : chunks.long2ObjectEntrySet()) {
			pieces[i++] = new Piece((int) (e.getLongKey() >> 32), (int) e.getLongKey(), e.getValue().toFloatArray());
		}
		return pieces;
	}

	private static Object add(Source source, Piece piece) {
		FloatBuffer buffer = MemoryUtil.memAllocFloat(piece.mesh.length);
		try {
			buffer.put(0, piece.mesh);
			return RtFarGeometry.add(scene, piece.chunkX * 16, source.y(), piece.chunkZ * 16, MemoryUtil.memAddress(buffer), piece.mesh.length / 12);
		} finally {
			MemoryUtil.memFree(buffer);
		}
	}

	private static void remove(Piece piece) {
		if (piece.handle != null && scene != null && RtFarGeometry.scene() == scene) RtFarGeometry.remove(scene, piece.handle);
		piece.handle = null;
		piece.loadedFrames = 0;
	}

	private static void drop(Meshed m) {
		for (var piece : m.pieces) remove(piece);
		m.pieces = new Piece[0];
		m.from = null;
	}

	/** Another world, or DH draws for itself again. */
	static void clear() {
		for (var m : MESHED.values()) drop(m);
		MESHED.clear();
	}
}
