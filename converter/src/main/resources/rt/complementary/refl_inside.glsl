// getWSR traces only from points inside the pack's voxel volume (64 blocks around the camera, 32 up and down): water seen
// from a height kept its screen-space reflection alone, which loses whatever leaves the screen as the view tilts. The TLAS
// holds every loaded section and the patched voxelRayTrace starts from playerPos, so voxelPos only has to pass the check.
voxelPos = clamp(voxelPos, vec3(0.5), vec3(sceneVoxelVolumeSize) - 0.5);
