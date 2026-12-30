/*
 * This file is part of True Darkness and is licensed to the project under
 * terms that are compatible with the GNU Lesser General Public License.
 * See the NOTICE file distributed with this work for additional information
 * regarding copyright ownership and licensing.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package grondag.darkness.mixin.client;

import grondag.darkness.Darkness;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.world.effect.MobEffects;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 26.1+ only. Replaces MixinLightTexture and MixinGameRenderer there, since the game now
 * collects the lightmap values before drawing and we can just change them. See build.gradle.kts.
 */
@Mixin(LightmapRenderStateExtractor.class)
@Environment(EnvType.CLIENT)
public class MixinLightmapExtractor {
    @Shadow @Final
    private GameRenderer renderer;
    @Shadow @Final
    private Minecraft minecraft;
    @Shadow
    private float blockLightFlicker;

    // The profiler pop only runs when every value was just recomputed, so nothing gets darkened twice.
    @Inject(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiling/ProfilerFiller;pop()V"))
    private void darkness_darkenLightmap(LightmapRenderState state, float partialTicks, CallbackInfo ci) {
        Darkness.updateLuminance(partialTicks, minecraft, renderer, blockLightFlicker);
        if (!Darkness.enabled) return;

        state.skyFactor *= Darkness.skyDarkness;
        state.skyLightColor = new Vector3f(state.skyLightColor).mul(Darkness.skyDarkness);

        // Cancels out the ambient light the game adds everywhere
        state.darknessEffectScale = Math.max(state.darknessEffectScale, (1.0f - Darkness.skyDarkness) * 0.15f);

        final float gamma = minecraft.options.gamma().get().floatValue() * Darkness.caveGammaFactor;
        final float darknessGamma = minecraft.player.getEffectBlendFactor(MobEffects.DARKNESS, partialTicks)
                * minecraft.options.darknessEffectScale().get().floatValue();
        state.brightness = Math.max(0.0f, gamma - darknessGamma);
    }
}
