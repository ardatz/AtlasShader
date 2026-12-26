// Ray traced sun/moon shadows on Distant Horizons terrain: the pack has no shadow lookup there at all (its map ends long
// before), so one opaque ray against the loaded terrain (0x01) and the far casters (0x40, RtFarGeometry).
float emrRtDhSun(vec3 playerPos, vec3 normal) {
	vec3 l = normalize(shadowModelViewInverse[2].xyz);
	if (gl_HelperInvocation || dot(normal, l) <= 0.0) return 1.0; // faces turned away are dark by the pack's own N.L
	rayQueryEXT rq;
	rayQueryInitializeEXT(rq, emrRtTlas, gl_RayFlagsOpaqueEXT | gl_RayFlagsTerminateOnFirstHitEXT, 0x41u,
			playerPos + normal * (0.05 + 0.003 * length(playerPos)), 0.05, l, 512.0);
	while (rayQueryProceedEXT(rq)) {}
	return rayQueryGetIntersectionTypeEXT(rq, true) == gl_RayQueryCommittedIntersectionNoneEXT ? 1.0 : 0.0;
}
