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
 * <p>The vertex interface the LOD renderer has to provide is Voxy's per quad data: location 0 {@code flat uvec4 vxInter}
 * (x quad flags: bit 0 cutout, 2-3 tint state, 4-6 face, 8-15 quad size - 1, 16-31 model id; y light index; z tint colour;
 * w material id), location 1 {@code vec2 vxUv}, the position inside the quad in blocks. Quads span several blocks, so the
 * fragment stage added here tiles Voxy's model atlas ({@code vxBlockAtlas}) itself, as Voxy's own fragment shader does.
 * The vertex stage added here is a placeholder.
 */
public final class VoxyPrograms {
	private VoxyPrograms() {}

	public static final String PROGRAM = "voxy_opaque";
	/** Water and other see-through LODs ({@code voxy_translucent.glsl}), blended over the opaque ones. */
	public static final String TRANSLUCENT = "voxy_translucent";

	private static final String ROOT = "shaders/";

	/** Voxy's LOD projection: the camera's with the LOD near and far planes (VoxyRenderSystem.getNearPlane). */
	private static final String PROJECTION = """
			mat4 vxMakeProj(mat4 p) {
			    float n = far <= 32.0 ? 8.0 : 16.0;
			    float f = 48000.0;
			    p[2][2] = -(f + n) / (f - n);
			    p[3][2] = -2.0 * f * n / (f - n);
			    return p;
			}
			""";

	/** The camera's matrices, and Voxy's derived from them. */
	private static final String CAMERA = """
			uniform mat4 gbufferModelView;
			uniform mat4 gbufferModelViewInverse;
			uniform mat4 gbufferPreviousModelView;
			uniform mat4 gbufferProjection;
			uniform mat4 gbufferPreviousProjection;
			""" + PROJECTION + """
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

	/** Voxy's lod/gl46/quads.frag around the pack's function (opaque and cutout quads). */
	private static final String MAIN = """
			void main() {
			    // the LODs have their own depth and draw into the targets the vanilla geometry just filled: never over it
			    if (texelFetch(depthtex0, ivec2(gl_FragCoord.xy), 0).r < 1.0) discard;
			    uint face = (vxInter.x >> 4) & 7u;
			    uint modelId = vxInter.x >> 16;
			    vec2 atlasCell = vec2(3.0, 2.0) * 256.0;
			    vec2 tile;
			    vec2 inTile = modf(vxUv, tile) / atlasCell;
			    vec2 texPos = inTile + vec2(modelId & 255u, (modelId >> 8) & 255u) / 256.0 + vec2(face >> 1, face & 1u) / atlasCell;
			    vec4 colour = textureGrad(vxBlockAtlas, texPos, dFdx(vxUv / atlasCell), dFdy(vxUv / atlasCell));
			    // merged quads: outside the quad's blocks, and cutouts by the unfiltered texel
			    vec2 last = vec2((vxInter.x >> 8) & 15u, (vxInter.x >> 12) & 15u);
			    if (any(notEqual(clamp(tile, vec2(0.0), last), tile))) discard;
			    vec4 texel = textureLod(vxBlockAtlas, texPos, 0.0);
			    if ((vxInter.x & 1u) == 1u && texel.a <= 0.1) discard;
			    colour.a = 1.0;
			    uint tintState = (vxInter.x >> 2) & 3u;
			    bool tinted = tintState == 2u || tintState == 1u && abs(texel.r - texel.g) < 0.02 && abs(texel.g - texel.b) < 0.02;
			    vec4 tint = tinted ? vec4(float((vxInter.z >> 16) & 255u), float((vxInter.z >> 8) & 255u), float(vxInter.z & 255u), 255.0) / 255.0 : vec4(1.0);
			    // face stays the quad data's, which also drives Voxy's own face shading. Voxy's GL shader derives its side from
			    // gl_FrontFacing, which depends on the pipeline's winding convention and is not relied on here
			    vec2 light = clamp(vec2((vxInter.y >> 4) & 15u, vxInter.y & 15u) / 15.0 * (15.0 / 16.0) + 0.5 / 16.0, vec2(8.0 / 256.0), vec2(248.0 / 256.0));
			    voxy_emitFragment(VoxyFragmentParameters(colour, tile, texPos, face, modelId, light, tint, vxInter.w));
			}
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

		String waterBody = text(pack, ROOT + "program/" + TRANSLUCENT + ".glsl");
		String translucent = waterBody == null ? null : replaceCamera(waterBody);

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
			put(files, folder + PROGRAM + ".fsh", fragment(defines, declarations, drawBuffers(json, "opaqueDrawBuffers"), PROGRAM, MAIN));
			put(files, folder + PROGRAM + ".vsh", VERTEX);
			String water = folder + TRANSLUCENT + ".glsl";
			if (translucent != null && pack.exists(water) && !files.containsKey(folder + TRANSLUCENT + ".fsh")) {
				List<String> waterDefines = text(pack, water).lines().map(String::strip).filter(l -> l.startsWith("#define ")).toList();
				put(files, folder + TRANSLUCENT + ".fsh",
						fragment(waterDefines, declarations, drawBuffers(json, "translucentDrawBuffers"), TRANSLUCENT, translucentMain()));
				put(files, folder + TRANSLUCENT + ".vsh", VERTEX);
			}
			added = true;
		}
		if (!added) return pack;
		put(files, ROOT + "program/voxy_opaque_body.glsl", patched);
		if (translucent != null) put(files, ROOT + "program/voxy_translucent_body.glsl", translucent);
		prepareOtherPrograms(pack, files);
		return PackSource.of(pack.name(), files);
	}

	/**
	 * What Iris does for the whole pack when Voxy is installed: {@code VOXY} defined, Voxy's matrices (here derived from the
	 * camera's) and depth textures. The pack's own LOD effects (screen space shadows with their history, ambient occlusion)
	 * are left to it: without them distant terrain was visibly brighter than loaded chunks whenever the sun is low.
	 */
	private static void prepareOtherPrograms(PackSource pack, SortedMap<String, byte[]> files) throws IOException {
		String uniforms = text(pack, ROOT + "lib/uniforms.glsl");
		String common = text(pack, ROOT + "lib/common.glsl");
		if (uniforms == null || common == null) return;
		int a = uniforms.indexOf("#ifdef VOXY\n    uniform int vxRenderDistance;");
		int b = a < 0 ? -1 : uniforms.indexOf("#endif", a);
		if (b < 0) return; // another pack layout: its programs stay without LODs
		put(files, ROOT + "lib/uniforms.glsl", uniforms.substring(0, a) + "#ifdef VOXY\n" + PROJECTION + """
				const int vxRenderDistance = 512;
				#define vxProj vxMakeProj(gbufferProjection)
				#define vxProjInv inverse(vxMakeProj(gbufferProjection))
				#define vxProjPrev vxMakeProj(gbufferPreviousProjection)
				#define vxModelView gbufferModelView
				#define vxModelViewInv gbufferModelViewInverse
				#define vxModelViewPrev gbufferPreviousModelView
				uniform sampler2D vxDepthTexOpaque;
				uniform sampler2D vxDepthTexTrans;
				""" + uniforms.substring(b));
		put(files, ROOT + "lib/common.glsl", "#ifndef VOXY\n#define VOXY\n#endif\n" + common);
		crossFade(pack, files, "gbuffers_terrain", "    float smoothnessD = 0.0, materialMask = 0.0;\n");
		crossFade(pack, files, "gbuffers_water", "    vec3 screenPos = vec3(gl_FragCoord.xy / vec2(viewWidth, viewHeight), gl_FragCoord.z);\n");
	}

	/**
	 * A newly built chunk section appears at once over its LOD, with shadows and ambient occlusion the LOD does not have.
	 * Instead it dissolves in over Sodium's chunk fade time: the share of pixels it draws follows {@code mc_chunkFade}, the
	 * LOD fills the rest (its fragments go where no vanilla depth was written), and temporal accumulation blends the two.
	 * The pack's own fade (from fog and sky light) is switched off. The discard sits before the pack's alpha test, so a
	 * depth prepass patched in there makes the same choice. {@code before}: the first such line after {@code void main()}.
	 */
	private static void crossFade(PackSource pack, SortedMap<String, byte[]> files, String program, String before) throws IOException {
		String path = ROOT + "program/" + program + ".glsl";
		String s = text(pack, path);
		if (s == null) return;
		String in = "    flat in float chunkFade;\n", out = "    flat out float chunkFade;\n";
		String set = "chunkFade = mc_chunkFade < 0.0 ? 1.0 : mc_chunkFade;";
		int main = s.indexOf("void main()");
		int at = main < 0 ? -1 : s.indexOf(before, main);
		if (at < 0 || !s.contains(in) || !s.contains(out) || !s.contains(set)) return; // another pack layout: it keeps its own fade
		s = s.substring(0, at) + FADE + s.substring(at);
		s = s.replace(in, in + "    flat in float vxChunkFade;\n").replace(out, out + "    flat out float vxChunkFade;\n")
				.replace(set, "vxChunkFade = mc_chunkFade < 0.0 ? 1.0 : mc_chunkFade;\n        chunkFade = 1.0;");
		put(files, path, s);
	}

	/** Interleaved gradient noise, moved every frame. */
	private static final String FADE = """
			    #ifdef IRIS_FEATURE_FADE_VARIABLE
			        if (vxChunkFade < 1.0 && fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))
			                + 0.6180339887 * mod(float(frameCounter), 64.0)) >= vxChunkFade) discard;
			    #endif
			""";

	/** Placeholder: the LOD mod brings its own vertex stage. */
	private static final String VERTEX = """
			#version 130
			flat out uvec4 vxInter;
			out vec2 vxUv;
			void main() {
			    vxInter = uvec4(0u);
			    vxUv = vec2(0.0);
			    gl_Position = ftransform();
			}
			""";

	/** {@link #MAIN} for see-through quads: texels keep their alpha, only empty ones are cut. */
	private static String translucentMain() {
		String opaque = "    if ((vxInter.x & 1u) == 1u && texel.a <= 0.1) discard;\n    colour.a = 1.0;\n";
		if (!MAIN.contains(opaque)) throw new IllegalStateException("LOD fragment layout changed");
		return MAIN.replace(opaque, "    if (texel.a == 0.0) discard;\n");
	}

	private static String fragment(List<String> defines, String declarations, String drawBuffers, String program, String main) {
		StringBuilder s = new StringBuilder("#version 130\n");
		defines.forEach(d -> s.append(d).append('\n'));
		s.append("#ifndef VOXY\n#define VOXY\n#endif\n");
		s.append("/* RENDERTARGETS: ").append(drawBuffers).append(" */\n");
		s.append("struct VoxyFragmentParameters { vec4 sampledColour; vec2 tile; vec2 uv; uint face; uint modelId; vec2 lightMap; vec4 tinting; uint customId; };\n");
		s.append("flat in uvec4 vxInter;\nin vec2 vxUv;\nuniform sampler2D vxBlockAtlas;\n");
		s.append(declarations);
		s.append("#include \"/program/").append(program).append("_body.glsl\"\n");
		s.append(main);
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
		samplers.put("depthtex0", "sampler2D"); // MAIN: behind vanilla geometry
		samplers.remove("tex"); // Iris's albedo unit would claim a set 0 binding, which is the LOD mod's
		samplers.forEach((n, type) -> s.append("uniform ").append(type).append(' ').append(n).append(";\n"));
		s.append("#define tex vxBlockAtlas\n"); // packs that sample the albedo (material detection) get the LOD atlas
		return s.toString();
	}

	private static String drawBuffers(String json, String key) {
		List<String> buffers = new ArrayList<>();
		Matcher m = Pattern.compile("\\d+").matcher(block(json, "\"" + key + "\"\\s*:\\s*\\[(.*?)\\]"));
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
