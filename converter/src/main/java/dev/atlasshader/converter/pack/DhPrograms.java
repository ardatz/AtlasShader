package dev.atlasshader.converter.pack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Distant Horizons terrain through the pack's own {@code dh_terrain} program. Off unless {@code atlasshader.dh} is true (the mod sets it when DH is installed).
 *
 * <p>Iris lets DH draw before the vanilla terrain, which then paints over it. Here DH draws after it into the same colour
 * targets with a depth buffer of its own, so its fragments have to stay off every pixel vanilla geometry already covers.
 */
public final class DhPrograms {
	private DhPrograms() {}

	public static final String PROGRAM = "dh_terrain";
	/** DH's water, blended over the opaque LODs after the deferred passes. */
	public static final String WATER = "dh_water";

	public static boolean enabled() {
		return Boolean.getBoolean("atlasshader.dh");
	}

	/** The pack with the behind-vanilla test around every {@code dh_terrain} fragment shader, else the pack itself. */
	public static PackSource apply(PackSource pack) throws IOException {
		SortedMap<String, byte[]> files = new TreeMap<>();
		for (String path : pack.list()) files.put(path, pack.read(path).orElseThrow());
		boolean changed = false;
		boolean declared = false;
		for (String path : pack.list()) {
			if (!path.endsWith(".glsl")) continue;
			if (pack.readString(path).orElse("").contains("uniform sampler2D depthtex0")) {
				declared = true;
				break;
			}
		}
		for (String path : pack.list()) {
			if (!path.startsWith("shaders/") || !path.endsWith("/" + PROGRAM + ".fsh") && !path.endsWith("/" + WATER + ".fsh")) continue;
			String source = pack.readString(path).orElseThrow().replace("\r\n", "\n");
			int version = source.indexOf("#version");
			int body = version < 0 ? -1 : source.indexOf('\n', version) + 1;
			if (body <= 0) continue;
			String wrapped = source.substring(0, body) + "#define main emr_dhBody\n" + source.substring(body)
					+ "\n#undef main\n" + (declared ? "" : "uniform sampler2D depthtex0;\n")
					+ "void main() {\n    if (texelFetch(depthtex0, ivec2(gl_FragCoord.xy), 0).r < 1.0) discard;\n    emr_dhBody();\n}\n";
			files.put(path, wrapped.getBytes(StandardCharsets.UTF_8));
			changed = true;
		}
		return changed ? PackSource.of(pack.name(), files) : pack;
	}
}
