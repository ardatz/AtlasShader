package dev.emrion.shaders.converter.pack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Packs written for Voxy under Iris bring a fragment function ({@code voxy_emitFragment}, {@code voxy_opaque.glsl} and
 * {@code voxy.json}) instead of an Iris program: the LOD mod owns the geometry. This adds a gbuffers program
 * {@code voxy_opaque} around it, so it is compiled like any other. Off unless {@code -Demberlight.voxy=true}: nothing draws
 * with the program yet.
 *
 * <p>The vertex interface the LOD renderer has to provide: {@code flat uvec4 vxInter} (x face, y block and sky light as two
 * unorm16, z tint RGBA8, w material id), {@code vec2 vxUv} into {@code sampler2D vxBlockAtlas}. The vertex stage added here
 * is a placeholder.
 */
public final class VoxyPrograms {
	private VoxyPrograms() {}

	public static final String PROGRAM = "voxy_opaque";

	private static final String ROOT = "shaders/";

	/** Voxy's LOD projection: the camera's with the LOD near and far planes. */
	private static final String CAMERA = """
			uniform mat4 gbufferModelView;
			uniform mat4 gbufferModelViewInverse;
			uniform mat4 gbufferPreviousModelView;
			uniform mat4 gbufferProjection;
			uniform mat4 gbufferPreviousProjection;
			mat4 vxMakeProj(mat4 p) {
			    float n = far <= 32.0 ? 8.0 : 16.0;
			    float f = 48000.0;
			    p[2][2] = -(f + n) / (f - n);
			    p[3][2] = -2.0 * f * n / (f - n);
			    return p;
			}
			mat4 vxProj = vxMakeProj(gbufferProjection);
			mat4 vxProjInv = inverse(vxMakeProj(gbufferProjection));
			mat4 vxProjPrev = vxMakeProj(gbufferPreviousProjection);
			mat4 vxModelView = gbufferModelView;
			mat4 vxModelViewInv = gbufferModelViewInverse;
			mat4 vxModelViewPrev = gbufferPreviousModelView;
			const int vxRenderDistance = 512;
			#define gbufferProjection vxProj
			#define gbufferProjectionInverse vxProjInv
			#define gbufferPreviousProjection vxProjPrev
			""";

	public static boolean enabled() {
		return Boolean.getBoolean("emberlight.voxy");
	}

	/** The pack with the added program in every dimension folder that has a Voxy fragment, else the pack itself. */
	public static PackSource apply(PackSource pack) throws IOException {
		String json = text(pack, ROOT + "program/voxy.json");
		String body = text(pack, ROOT + "program/voxy_opaque.glsl");
		if (json == null || body == null) return pack;
		String patched = replaceCamera(body);
		if (patched == null) return pack;

		SortedMap<String, byte[]> files = new TreeMap<>();
		for (String path : pack.list()) files.put(path, pack.read(path).orElseThrow());
		String declarations = declarations(pack, json);
		boolean added = false;
		for (String path : pack.list()) {
			if (!path.startsWith(ROOT) || !path.endsWith("/voxy_opaque.glsl") || path.equals(ROOT + "program/voxy_opaque.glsl")) continue;
			String folder = path.substring(0, path.length() - "voxy_opaque.glsl".length());
			if (files.containsKey(folder + PROGRAM + ".fsh")) continue;
			// the dimension file: its defines, then an include of the shared body
			List<String> defines = text(pack, path).lines().map(String::strip).filter(l -> l.startsWith("#define ")).toList();
			put(files, folder + PROGRAM + ".fsh", fragment(defines, declarations, drawBuffers(json)));
			put(files, folder + PROGRAM + ".vsh", """
					#version 130
					flat out uvec4 vxInter;
					out vec2 vxUv;
					void main() {
					    vxInter = uvec4(0u);
					    vxUv = vec2(0.0);
					    gl_Position = ftransform();
					}
					""");
			added = true;
		}
		if (!added) return pack;
		put(files, ROOT + "program/voxy_opaque_body.glsl", patched);
		return PackSource.of(pack.name(), files);
	}

	private static String fragment(List<String> defines, String declarations, String drawBuffers) {
		StringBuilder s = new StringBuilder("#version 130\n");
		defines.forEach(d -> s.append(d).append('\n'));
		s.append("#ifndef VOXY\n#define VOXY\n#endif\n");
		s.append("/* RENDERTARGETS: ").append(drawBuffers).append(" */\n");
		s.append("struct VoxyFragmentParameters { vec4 sampledColour; vec2 tile; vec2 uv; uint face; uint modelId; vec2 lightMap; vec4 tinting; uint customId; };\n");
		s.append("flat in uvec4 vxInter;\nin vec2 vxUv;\nuniform sampler2D vxBlockAtlas;\n");
		s.append(declarations);
		s.append("#include \"/program/voxy_opaque_body.glsl\"\n");
		s.append("""
				void main() {
				    vec4 colour = texture2D(vxBlockAtlas, vxUv);
				    vec2 light = vec2(float(vxInter.y & 65535u), float(vxInter.y >> 16)) / 65535.0;
				    vec4 tint = vec4(float(vxInter.z & 255u), float((vxInter.z >> 8) & 255u), float((vxInter.z >> 16) & 255u), 255.0) / 255.0;
				    voxy_emitFragment(VoxyFragmentParameters(colour, vec2(0.0), vxUv, vxInter.x, 0u, light, tint, vxInter.w));
				}
				""");
		return s.toString();
	}

	/** The body declares gbuffer matrices as copies of Voxy's uniforms; here they derive from the camera's instead. */
	private static String replaceCamera(String body) {
		int a = body.indexOf("mat4 gbufferModelView = vxModelView;");
		String last = "mat4 gbufferPreviousProjection = vxProjPrev;";
		int b = body.indexOf(last);
		return a < 0 || b < a ? null : body.substring(0, a) + CAMERA + body.substring(b + last.length());
	}

	/** The uniforms and samplers voxy.json lists (Voxy declares them under Iris), typed from the pack's own declarations. */
	private static String declarations(PackSource pack, String json) throws IOException {
		String glsl = nonNull(text(pack, ROOT + "lib/uniforms.glsl")) + nonNull(text(pack, ROOT + "lib/common.glsl"));
		String properties = nonNull(text(pack, ROOT + "shaders.properties"));
		StringBuilder s = new StringBuilder();
		Matcher names = Pattern.compile("\"(\\w+)\"").matcher(block(json, "\"uniforms\"\\s*:\\s*\\[(.*?)\\]"));
		while (names.find()) {
			String n = names.group(1);
			if (n.startsWith("vx")) continue; // CAMERA
			String type = first(glsl, "(?m)^\\s*uniform\\s+(\\w+)\\s+[\\w\\s,]*\\b" + n + "\\b[\\w\\s,]*;");
			if (type == null) type = first(properties, "(?m)^\\s*(?:uniform|variable)\\.(\\w+)\\." + n + "\\s*=");
			if (type != null) s.append("uniform ").append(type).append(' ').append(n).append(";\n");
		}
		Map<String, String> samplers = new LinkedHashMap<>();
		Matcher entries = Pattern.compile("\"(\\w+)\"\\s*:\\s*\"(\\w+)\"").matcher(block(json, "\"samplers\"\\s*:\\s*\\{(.*?)\\}"));
		while (entries.find()) samplers.put(entries.group(1), entries.group(2));
		samplers.forEach((n, type) -> s.append("uniform ").append(type).append(' ').append(n).append(";\n"));
		return s.toString();
	}

	private static String drawBuffers(String json) {
		List<String> buffers = new ArrayList<>();
		Matcher m = Pattern.compile("\\d+").matcher(block(json, "\"opaqueDrawBuffers\"\\s*:\\s*\\[(.*?)\\]"));
		while (m.find()) buffers.add(m.group());
		return buffers.isEmpty() ? "0" : String.join(",", buffers);
	}

	private static String block(String json, String regex) {
		return nonNull(first(json, "(?s)" + regex));
	}

	private static String first(String text, String regex) {
		Matcher m = Pattern.compile(regex).matcher(text);
		return m.find() ? m.group(1) : null;
	}

	private static String nonNull(String s) {
		return s == null ? "" : s;
	}

	private static String text(PackSource pack, String path) throws IOException {
		return pack.readString(path).map(s -> s.replace("\r\n", "\n")).orElse(null);
	}

	private static void put(SortedMap<String, byte[]> files, String path, String text) {
		files.put(path, text.getBytes(StandardCharsets.UTF_8));
	}
}
