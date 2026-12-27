/*
 * SPDX-License-Identifier: MIT (mod/native/LICENSE)
 *
 * AtlasShader's DLSS bridge: a flat C API (called from dev.atlasshader.mod.upscale.Dlss through Java FFM) over the
 * NGX core that every NVIDIA display driver installs (libnvidia-ngx.so.1 on Linux, _nvngx.dll on Windows). The core is
 * opened at run time. No NVIDIA SDK header or library is used or linked, so this file and the binaries built from it
 * contain no NVIDIA code; only the Vulkan headers are needed.
 *
 * The declarations below describe the driver's binary interface (NGX API 1.5) for interoperability: entry point names,
 * structure layouts, the parameter object's method order and the parameter names. The layouts and names matter byte for
 * byte.
 */
#include <initializer_list>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>
#include <vulkan/vulkan.h>

#ifdef _WIN32
#include <windows.h>
#define EXPORT extern "C" __declspec(dllexport)
#else
#include <dlfcn.h>
#include <pthread.h>
#define EXPORT extern "C" __attribute__((visibility("default")))
#endif

namespace ngx {

typedef int Result;
const Result Ok = 1;
const Result Unavailable = (Result) 0xBAD00001u;      /* no driver core here */
const Result BadParameter = (Result) 0xBAD00005u;
static bool failed(Result r) { return ((uint32_t) r & 0xFFF00000u) == 0xBAD00000u; }

const int ApiVersion = 0x15;
enum { SuperSampling = 1, FrameGeneration = 11, RayReconstruction = 13 };

struct Handle;
struct D3D11Resource; /* two slots of the method table that Vulkan never calls */
struct D3D12Resource;

/* The driver's parameter map. The order of these virtual methods is the interface. */
struct Parameters {
	virtual void Set(const char *, unsigned long long) = 0;
	virtual void Set(const char *, float) = 0;
	virtual void Set(const char *, double) = 0;
	virtual void Set(const char *, unsigned int) = 0;
	virtual void Set(const char *, int) = 0;
	virtual void Set(const char *, D3D11Resource *) = 0;
	virtual void Set(const char *, D3D12Resource *) = 0;
	virtual void Set(const char *, void *) = 0;
	virtual Result Get(const char *, unsigned long long *) const = 0;
	virtual Result Get(const char *, float *) const = 0;
	virtual Result Get(const char *, double *) const = 0;
	virtual Result Get(const char *, unsigned int *) const = 0;
	virtual Result Get(const char *, int *) const = 0;
	virtual Result Get(const char *, D3D11Resource **) const = 0;
	virtual Result Get(const char *, D3D12Resource **) const = 0;
	virtual Result Get(const char *, void **) const = 0;
	virtual void Reset() = 0;
};

struct Image { /* a Vulkan image view as NGX takes it */
	VkImageView view;
	VkImage image;
	VkImageSubresourceRange range;
	VkFormat format;
	unsigned width, height;
	/* the interface has a union with a smaller buffer record here; images only */
	int type; /* 0 = image view */
	bool readWrite;
};
static_assert(sizeof(Image) == 56 && offsetof(Image, type) == 48 && offsetof(Image, readWrite) == 52, "resource layout");

struct PathList { const wchar_t *const *paths; unsigned count; };
struct Logging { void (*callback)(const char *, int, int); int level; bool disableOtherSinks; };
struct CommonInfo { PathList pathList; void *internal; Logging logging; };
static_assert(sizeof(CommonInfo) == 40 && offsetof(CommonInfo, logging) == 24, "common info layout");

struct Core {
	Result (*init)(const char *project, int engine, const char *engineVersion, const wchar_t *dataPath, VkInstance, VkPhysicalDevice,
			VkDevice, PFN_vkGetInstanceProcAddr, PFN_vkGetDeviceProcAddr, int version, const CommonInfo *);
	Result (*capabilities)(Parameters **);
	Result (*destroyParameters)(Parameters *);
	Result (*shutdown)(VkDevice, int *devicesLeft);
	Result (*create)(VkCommandBuffer, int feature, Parameters *, Handle **);
	Result (*evaluate)(VkCommandBuffer, const Handle *, const Parameters *, void *progress);
	Result (*release)(Handle *);
	Result (*requiredExtensions)(unsigned *, const char ***, unsigned *, const char ***);
};

} // namespace ngx

/* ---- the driver's core ---------------------------------------------------------------------------------------------- */

#ifdef _WIN32
static HMODULE openCore() {
	/* where the driver installer says NGX lives; no search by bare name, which a planted DLL could answer */
	static const wchar_t *const keys[][2] = {
		{L"SYSTEM\\CurrentControlSet\\Services\\nvlddmkm\\Parameters\\NGXCore", L"NGXPath"},
		{L"SYSTEM\\CurrentControlSet\\Services\\nvlddmkm\\NGXCore", L"NGXPath"},
		{L"SOFTWARE\\NVIDIA Corporation\\Global\\NGXCore", L"FullPath"},
	};
	for (auto &key : keys) {
		wchar_t dir[1024], file[1100];
		DWORD size = sizeof dir;
		if (RegGetValueW(HKEY_LOCAL_MACHINE, key[0], key[1], RRF_RT_REG_SZ, NULL, dir, &size) != ERROR_SUCCESS) continue;
		for (const wchar_t *name : {L"_nvngx.dll", L"nvngx.dll"}) {
			_snwprintf_s(file, 1100, _TRUNCATE, L"%ls\\%ls", dir, name);
			if (HMODULE m = LoadLibraryExW(file, NULL, LOAD_WITH_ALTERED_SEARCH_PATH)) return m;
		}
	}
	return NULL;
}
static void *symbol(HMODULE m, const char *name) { return (void *) GetProcAddress(m, name); }
static SRWLOCK logLock = SRWLOCK_INIT;
#define LOCK() AcquireSRWLockExclusive(&logLock)
#define UNLOCK() ReleaseSRWLockExclusive(&logLock)
/* the mod passes UTF-8 */
static bool widen(wchar_t *out, const char *in) { return MultiByteToWideChar(CP_UTF8, 0, in, -1, out, 4096) > 0; }
#else
static void *openCore() {
	void *m = dlopen("libnvidia-ngx.so.1", RTLD_NOW | RTLD_LOCAL);
	return m ? m : dlopen("libnvidia-ngx.so", RTLD_NOW | RTLD_LOCAL);
}
static void *symbol(void *m, const char *name) { return dlsym(m, name); }
static pthread_mutex_t logLock = PTHREAD_MUTEX_INITIALIZER;
#define LOCK() pthread_mutex_lock(&logLock)
#define UNLOCK() pthread_mutex_unlock(&logLock)
static bool widen(wchar_t *out, const char *in) { return mbstowcs(out, in, 4095) != (size_t) -1; }
#endif

template <class F> static bool bind(decltype(openCore()) m, F &into, const char *name) {
	into = reinterpret_cast<F>(symbol(m, name));
	return into != NULL;
}

/* NULL where there is no NVIDIA driver or its core lacks an entry point. Loaded once and never unloaded. */
static const ngx::Core *core() {
	static ngx::Core c;
	static const bool ok = [] {
		auto m = openCore();
		return m && bind(m, c.init, "NVSDK_NGX_VULKAN_Init_ProjectID_Ext")
				&& bind(m, c.capabilities, "NVSDK_NGX_VULKAN_GetCapabilityParameters")
				&& bind(m, c.destroyParameters, "NVSDK_NGX_VULKAN_DestroyParameters")
				&& bind(m, c.shutdown, "NVSDK_NGX_VULKAN_Shutdown1")
				&& bind(m, c.create, "NVSDK_NGX_VULKAN_CreateFeature")
				&& bind(m, c.evaluate, "NVSDK_NGX_VULKAN_EvaluateFeature")
				&& bind(m, c.release, "NVSDK_NGX_VULKAN_ReleaseFeature")
				&& bind(m, c.requiredExtensions, "NVSDK_NGX_VULKAN_RequiredExtensions");
	}();
	return ok ? &c : NULL;
}

static ngx::Parameters *params;
/* a fixed GUID-like project id for NGX's "custom engine" path */
static const char *PROJECT_ID = "6e2d1f0a-4c1b-4f5e-9a57-656d6265726c";

/* NGX's last log lines (its own threads call back too): the mod logs them when init or feature creation fails. */
static char logRing[16][512];
static unsigned logNext;

static void onLog(const char *message, int, int) {
	LOCK();
	snprintf(logRing[logNext++ % 16], sizeof logRing[0], "%s", message);
	UNLOCK();
}

/* Copies the buffered NGX log lines (oldest first) into buf and clears them. */
EXPORT void atlasshader_ngx_log(char *buf, unsigned size) {
	size_t n = 0;
	buf[0] = 0;
	LOCK();
	for (unsigned i = logNext > 16 ? logNext - 16 : 0; i < logNext && n + 1 < size; i++) {
		int w = snprintf(buf + n, size - n, "%s%s", logRing[i % 16], strchr(logRing[i % 16], '\n') ? "" : "\n");
		if (w > 0) n += (size_t) w;
	}
	logNext = 0;
	UNLOCK();
}

/* ---- set up -------------------------------------------------------------------------------------------------------- */

EXPORT int atlasshader_ngx_required_extensions(unsigned *instanceCount, const char ***instanceExts, unsigned *deviceCount, const char ***deviceExts) {
	const ngx::Core *c = core();
	return c ? c->requiredExtensions(instanceCount, instanceExts, deviceCount, deviceExts) : ngx::Unavailable;
}

/* dataPath: logs; snippetDir: where libnvidia-ngx-dlss.so.* / nvngx_dlss.dll lies (UTF-8). Returns an NGX result. */
EXPORT int atlasshader_ngx_init(VkInstance instance, VkPhysicalDevice pd, VkDevice device, PFN_vkGetInstanceProcAddr gipa,
		PFN_vkGetDeviceProcAddr gdpa, const char *dataPath, const char *snippetDir, int verbose) {
	const ngx::Core *c = core();
	if (!c) return ngx::Unavailable;
	/* static: the core may keep these pointers for as long as it is up */
	static wchar_t data[4096], dir[4096];
	static const wchar_t *paths[1] = {dir};
	static ngx::CommonInfo info;
	if (!widen(data, dataPath) || !widen(dir, snippetDir)) return ngx::BadParameter;
	data[4095] = dir[4095] = 0;
	info.pathList = {paths, 1};
	info.logging = {onLog, verbose ? 2 : 1, false};
	ngx::Result r = c->init(PROJECT_ID, 0 /* custom engine */, "0.1", data, instance, pd, device, gipa, gdpa, ngx::ApiVersion, &info);
	if (ngx::failed(r)) return r;
	r = c->capabilities(&params);
	if (ngx::failed(r)) { /* a failure must leave NGX down: the mod only shuts down what init reported as up */
		params = NULL;
		int left = 0;
		c->shutdown(device, &left);
	}
	return r;
}

static int availability(const char *availableName, const char *driverName, int *needsDriver) {
	if (!params) return -1;
	int available = 0, needs = 0;
	params->Get(availableName, &available);
	params->Get(driverName, &needs);
	*needsDriver = needs;
	return available;
}

/* 1 = available; 0 = not (needsDriver set when a newer driver is required); -1 = NGX not initialised. */
EXPORT int atlasshader_ngx_available(int *needsDriver) {
	return availability("SuperSampling.Available", "SuperSampling.NeedsUpdatedDriver", needsDriver);
}

EXPORT int atlasshader_ngx_rr_available(int *needsDriver) {
	return availability("SuperSamplingDenoising.Available", "SuperSamplingDenoising.NeedsUpdatedDriver", needsDriver);
}

EXPORT int atlasshader_ngx_dlssg_available(int *needsDriver) {
	return availability("FrameGeneration.Available", "FrameGeneration.NeedsUpdatedDriver", needsDriver);
}

/* ---- parameter helpers --------------------------------------------------------------------------------------------- */

static void u(const char *name, unsigned value) { params->Set(name, value); }
static void i(const char *name, int value) { params->Set(name, value); }
static void f(const char *name, float value) { params->Set(name, value); }
static void p(const char *name, const void *value) { params->Set(name, const_cast<void *>(value)); }

static ngx::Image image(const uint64_t *iv /* image, view */, int format, unsigned w, unsigned h, int aspect, bool readWrite) {
	ngx::Image out = {};
	out.image = (VkImage) iv[0];
	out.view = (VkImageView) iv[1];
	out.range = {(VkImageAspectFlags) aspect, 0, 1, 0, 1};
	out.format = (VkFormat) format;
	out.width = w;
	out.height = h;
	out.readWrite = readWrite;
	return out;
}

static void sizes(unsigned w, unsigned h) {
	u("CreationNodeMask", 1);
	u("VisibilityNodeMask", 1);
	u("Width", w);
	u("Height", h);
}

static int createScaler(VkCommandBuffer cb, int feature, unsigned rw, unsigned rh, unsigned dw, unsigned dh, int perfQuality,
		int flags, void **handle) {
	sizes(rw, rh);
	u("OutWidth", dw);
	u("OutHeight", dh);
	i("PerfQualityValue", perfQuality);
	i("DLSS.Feature.Create.Flags", flags);
	i("DLSS.Enable.Output.Subrects", 0);
	return core()->create(cb, feature, params, (ngx::Handle **) handle);
}

/* what Super Resolution and Ray Reconstruction take alike; the images must stay alive until the evaluate call */
static void common(const ngx::Image *color, const ngx::Image *depth, const ngx::Image *motion, const ngx::Image *output,
		const ngx::Image *bias, unsigned rw, unsigned rh, float jitterX, float jitterY, float mvScaleX, float mvScaleY, int reset,
		float frameMs) {
	p("Color", color);
	p("Output", output);
	p("Depth", depth);
	p("MotionVectors", motion);
	p("DLSS.Input.Bias.Current.Color.Mask", bias);
	p("TransparencyMask", NULL);
	p("ExposureTexture", NULL);
	f("Jitter.Offset.X", jitterX);
	f("Jitter.Offset.Y", jitterY);
	f("MV.Scale.X", mvScaleX == 0.0f ? 1.0f : mvScaleX);
	f("MV.Scale.Y", mvScaleY == 0.0f ? 1.0f : mvScaleY);
	i("Reset", reset);
	f("DLSS.Pre.Exposure", 1.0f);
	f("DLSS.Exposure.Scale", 1.0f);
	f("FrameTimeDeltaInMsec", frameMs);
	u("DLSS.Render.Subrect.Dimensions.Width", rw);
	u("DLSS.Render.Subrect.Dimensions.Height", rh);
}

/* ---- DLSS Super Resolution ------------------------------------------------------------------------------------------ */

static unsigned dlssPreset; /* 0 = NGX's default for the title, A = 1 ... */

/* The render preset (A = 1 ... M = 13) for DLSS SR features created from now on; 0 = NGX's default. */
EXPORT void atlasshader_ngx_set_preset(unsigned preset) {
	dlssPreset = preset;
}

/* perfQuality and flags: NGX's values. Records into cb. */
EXPORT int atlasshader_ngx_create(VkCommandBuffer cb, unsigned rw, unsigned rh, unsigned dw, unsigned dh, int perfQuality, int flags, void **handle) {
	if (!params) return ngx::BadParameter;
	/* ATLASSHADER_DLSS_PRESET=K|L|M...: overrides the preset for A/B tests. Always set: the parameters outlive a feature */
	const char *env = getenv("ATLASSHADER_DLSS_PRESET");
	unsigned v = env && env[0] >= 'A' && env[0] <= 'Z' ? (unsigned) (env[0] - 'A' + 1) : dlssPreset;
	for (const char *name : {"DLSS.Hint.Render.Preset.DLAA", "DLSS.Hint.Render.Preset.Quality", "DLSS.Hint.Render.Preset.Balanced",
			"DLSS.Hint.Render.Preset.Performance", "DLSS.Hint.Render.Preset.UltraPerformance", "DLSS.Hint.Render.Preset.UltraQuality"})
		u(name, v);
	return createScaler(cb, ngx::SuperSampling, rw, rh, dw, dh, perfQuality, flags, handle);
}

static int evaluate(VkCommandBuffer cb, void *handle, const uint64_t *images, const int *formats, unsigned rw, unsigned rh,
		unsigned dw, unsigned dh, float jitterX, float jitterY, float mvScaleX, float mvScaleY, int reset, float frameMs, bool mask) {
	if (!params) return ngx::BadParameter;
	ngx::Image color = image(images + 0, formats[0], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image depth = image(images + 2, formats[1], rw, rh, VK_IMAGE_ASPECT_DEPTH_BIT, false);
	ngx::Image motion = image(images + 4, formats[2], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image output = image(images + 6, formats[3], dw, dh, VK_IMAGE_ASPECT_COLOR_BIT, true);
	ngx::Image bias = {};
	if (mask) bias = image(images + 8, formats[4], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	common(&color, &depth, &motion, &output, mask ? &bias : NULL, rw, rh, jitterX, jitterY, mvScaleX, mvScaleY, reset, frameMs);
	f("Sharpness", 0.0f);
	return core()->evaluate(cb, (const ngx::Handle *) handle, params, NULL);
}

/* images: {color, depth, motion, output} x {image, view}; formats likewise; render and display size. */
EXPORT int atlasshader_ngx_evaluate(VkCommandBuffer cb, void *handle, const uint64_t *images, const int *formats, unsigned rw, unsigned rh,
		unsigned dw, unsigned dh, float jitterX, float jitterY, float mvScaleX, float mvScaleY, int reset, float frameMs) {
	return evaluate(cb, handle, images, formats, rw, rh, dw, dh, jitterX, jitterY, mvScaleX, mvScaleY, reset, frameMs, false);
}

/* The same plus a bias-current-colour mask (r channel, render size) as fifth image / format. */
EXPORT int atlasshader_ngx_evaluate_mask(VkCommandBuffer cb, void *handle, const uint64_t *images, const int *formats, unsigned rw, unsigned rh,
		unsigned dw, unsigned dh, float jitterX, float jitterY, float mvScaleX, float mvScaleY, int reset, float frameMs) {
	return evaluate(cb, handle, images, formats, rw, rh, dw, dh, jitterX, jitterY, mvScaleX, mvScaleY, reset, frameMs, true);
}

/* ---- DLSS Ray Reconstruction ---------------------------------------------------------------------------------------- */

/* Roughness packed into normals.w, hardware (window) depth. Records into cb. */
EXPORT int atlasshader_ngx_rr_create(VkCommandBuffer cb, unsigned rw, unsigned rh, unsigned dw, unsigned dh, int perfQuality, int flags, void **handle) {
	if (!params) return ngx::BadParameter;
	i("DLSS.Denoise.Mode", 1);    /* unified denoiser and upscaler */
	u("DLSS.Roughness.Mode", 1);  /* packed */
	u("DLSS.Use.HW.Depth", 1);
	return createScaler(cb, ngx::RayReconstruction, rw, rh, dw, dh, perfQuality, flags, handle);
}

/*
 * images: {color, depth, motion, output, diffuse albedo, specular albedo, normals (xyz world, w roughness), bias mask,
 * particle mask} x {image, view}; formats likewise (the bias mask is used when mask != 0, the particle mask when its image is
 * not 0). matrices: worldToView, viewToClip, row-major (NGX's left-multiplication convention).
 */
EXPORT int atlasshader_ngx_rr_evaluate(VkCommandBuffer cb, void *handle, const uint64_t *images, const int *formats, unsigned rw, unsigned rh,
		unsigned dw, unsigned dh, float jitterX, float jitterY, float mvScaleX, float mvScaleY, int reset, float frameMs, int mask, float *matrices) {
	if (!params) return ngx::BadParameter;
	ngx::Image color = image(images + 0, formats[0], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image depth = image(images + 2, formats[1], rw, rh, VK_IMAGE_ASPECT_DEPTH_BIT, false);
	ngx::Image motion = image(images + 4, formats[2], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image output = image(images + 6, formats[3], dw, dh, VK_IMAGE_ASPECT_COLOR_BIT, true);
	ngx::Image diffuse = image(images + 8, formats[4], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image specular = image(images + 10, formats[5], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image normals = image(images + 12, formats[6], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image bias = {}, particles = {};
	if (mask) bias = image(images + 14, formats[7], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	if (images[16]) particles = image(images + 16, formats[8], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	common(&color, &depth, &motion, &output, mask ? &bias : NULL, rw, rh, jitterX, jitterY, mvScaleX, mvScaleY, reset, frameMs);
	p("DLSS.Input.DiffuseAlbedo", &diffuse);
	p("DLSS.Input.SpecularAlbedo", &specular);
	p("GBuffer.Normals", &normals);
	p("GBuffer.Roughness", &normals);
	p("IsParticleMask", images[16] ? &particles : NULL);
	p("WorldToViewMatrix", matrices);
	p("ViewToClipMatrix", matrices + 16);
	return core()->evaluate(cb, (const ngx::Handle *) handle, params, NULL);
}

/* ---- DLSS Frame Generation ------------------------------------------------------------------------------------------ */

EXPORT int atlasshader_ngx_dlssg_create(VkCommandBuffer cb, unsigned dw, unsigned dh, unsigned rw, unsigned rh, int backbufferFormat, void **handle) {
	(void) rw;
	(void) rh;
	if (!params) return ngx::BadParameter;
	sizes(dw, dh);
	u("DLSSG.BackbufferFormat", (unsigned) backbufferFormat);
	return core()->create(cb, ngx::FrameGeneration, params, (ngx::Handle **) handle);
}

static void rect(const char *name, unsigned w, unsigned h) {
	char full[96];
	snprintf(full, sizeof full, "DLSSG.%sSubrectBaseX", name);
	u(full, 0);
	snprintf(full, sizeof full, "DLSSG.%sSubrectBaseY", name);
	u(full, 0);
	snprintf(full, sizeof full, "DLSSG.%sSubrectWidth", name);
	u(full, w);
	snprintf(full, sizeof full, "DLSSG.%sSubrectHeight", name);
	u(full, h);
}

/*
 * images: {backbuffer, hudless, depth, motion, output} x {image, view}; formats likewise. matrices: 4 row-major 4x4
 * (viewToClip, clipToView, clipToPrevClip, prevClipToClip). camera: pos[3], up[3], right[3], fwd[3], near, far, fov, aspect.
 */
EXPORT int atlasshader_ngx_dlssg_evaluate(VkCommandBuffer cb, void *handle, const uint64_t *images, const int *formats, unsigned rw, unsigned rh,
		unsigned dw, unsigned dh, const float *matrices, const float *camera, float jitterX, float jitterY, float mvScaleX, float mvScaleY,
		int reset) {
	if (!params) return ngx::BadParameter;
	static const float identity[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
	ngx::Image backbuffer = image(images + 0, formats[0], dw, dh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image hudless = image(images + 2, formats[1], dw, dh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image depth = image(images + 4, formats[2], rw, rh, VK_IMAGE_ASPECT_DEPTH_BIT, false);
	ngx::Image motion = image(images + 6, formats[3], rw, rh, VK_IMAGE_ASPECT_COLOR_BIT, false);
	ngx::Image output = image(images + 8, formats[4], dw, dh, VK_IMAGE_ASPECT_COLOR_BIT, true);
	p("DLSSG.Backbuffer", &backbuffer);
	p("DLSSG.HUDLess", &hudless);
	p("DLSSG.Depth", &depth);
	p("DLSSG.MVecs", &motion);
	p("DLSSG.OutputInterpolated", &output);
	u("DLSSG.MultiFrameCount", 1);
	u("DLSSG.MultiFrameIndex", 1);
	p("DLSSG.CameraViewToClip", matrices);
	p("DLSSG.ClipToCameraView", matrices + 16);
	p("DLSSG.ClipToLensClip", identity);
	p("DLSSG.ClipToPrevClip", matrices + 32);
	p("DLSSG.PrevClipToClip", matrices + 48);
	f("DLSSG.JitterOffsetX", jitterX);
	f("DLSSG.JitterOffsetY", jitterY);
	f("DLSSG.MvecScaleX", mvScaleX);
	f("DLSSG.MvecScaleY", mvScaleY);
	f("DLSSG.CameraPinholeOffsetX", 0.0f);
	f("DLSSG.CameraPinholeOffsetY", 0.0f);
	static const char *const vectors[12] = {"DLSSG.CameraPosX", "DLSSG.CameraPosY", "DLSSG.CameraPosZ", "DLSSG.CameraUpX",
			"DLSSG.CameraUpY", "DLSSG.CameraUpZ", "DLSSG.CameraRightX", "DLSSG.CameraRightY", "DLSSG.CameraRightZ", "DLSSG.CameraFwdX",
			"DLSSG.CameraFwdY", "DLSSG.CameraFwdZ"};
	for (int n = 0; n < 12; n++) f(vectors[n], camera[n]);
	f("DLSSG.CameraNear", camera[12]);
	f("DLSSG.CameraFar", camera[13]);
	f("DLSSG.CameraFOV", camera[14]);
	f("DLSSG.CameraAspectRatio", camera[15]);
	u("DLSSG.ColorBuffersHDR", 0);
	u("DLSSG.DepthInverted", 0);
	u("DLSSG.CameraMotionIncluded", 1);
	u("DLSSG.Reset", reset != 0);
	u("DLSSG.AutomodeOverrideReset", 0);
	u("DLSSG.NotRenderingGameFrames", 0);
	u("DLSSG.OrthoProjection", 0);
	f("DLSSG.MvecInvalidValue", 0.0f);
	u("DLSSG.MvecDilated", 0);
	u("DLSSG.MenuDetectionEnabled", 0);
	f("DLSSG.MinRelativeLinearDepthObjectSeparation", 40.0f);
	rect("MVecs", rw, rh);
	rect("Depth", rw, rh);
	rect("HUDLess", dw, dh);
	rect("InputBackbuffer", dw, dh);
	rect("OutputInterpolated", dw, dh);
	return core()->evaluate(cb, (const ngx::Handle *) handle, params, NULL);
}

/* ---- tear down ------------------------------------------------------------------------------------------------------ */

EXPORT int atlasshader_ngx_release(void *handle) {
	const ngx::Core *c = core();
	return c ? c->release((ngx::Handle *) handle) : ngx::Unavailable;
}

EXPORT int atlasshader_ngx_shutdown(VkDevice device) {
	const ngx::Core *c = core();
	if (!c) return ngx::Unavailable;
	if (params) c->destroyParameters(params);
	params = NULL;
	int left = 0;
	return c->shutdown(device, &left);
}
