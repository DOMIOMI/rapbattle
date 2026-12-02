package dev.rapbattle.client.mixin;

import dev.rapbattle.client.ClientBattle;
import dev.rapbattle.client.ClientConfig;
import net.minecraft.client.sound.MusicTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft's own background music would fight the beat, so while a battle is on the music tracker is simply not
 * ticked: no track starts, and the option itself is left alone (nothing to restore if the game crashes mid-battle).
 */
@Mixin(MusicTracker.class)
public class GameMusicMixin {

	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void rapbattle$silenceMusic(CallbackInfo ci) {
		if (!ClientConfig.get().muteGameMusicInBattle) return;
		if (ClientBattle.view == null) return;
		// A track that started before the battle (or before the option was turned on) would otherwise play on: stopping
		// it here costs nothing when there is no music and makes the switch take effect at once, both ways.
		((MusicTracker) (Object) this).stop();
		ci.cancel();
	}
}
