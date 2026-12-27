package dev.atlasshader.mod.mixin;

import dev.atlasshader.mod.upscale.ObjectMotion;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Why: object motion vectors match an entity's vertices across frames by its id, which the render state does not carry. */
@Mixin(EntityRenderState.class)
public class EntityRenderStateMixin implements ObjectMotion.Owned {
	@Unique private int atlasshader$entityId = -1;

	@Override
	public int atlasshader$entityId() {
		return atlasshader$entityId;
	}

	@Override
	public void atlasshader$setEntityId(int id) {
		atlasshader$entityId = id;
	}
}
