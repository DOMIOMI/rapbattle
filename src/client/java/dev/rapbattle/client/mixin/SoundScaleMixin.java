package dev.rapbattle.client.mixin;

import dev.rapbattle.client.ClientConfig;
import dev.rapbattle.client.ScaledSound;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundSystem;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The crowd slider, applied to the crowd's own sounds.
 * <p>
 * The beat is ours and is a {@link dev.rapbattle.client.LiveSound}, so it reads the settings itself every tick. The
 * crowd, the shouts and the solos are played by the server and arrive here as sounds the client builds from a packet:
 * they cannot carry the slider, so the sound is wrapped in a {@link ScaledSound} on its way into the engine. The
 * wrapper is tickable, which is what makes the engine re-read its volume every tick - a slider moved in the middle of a
 * cheer is heard before the cheer ends.
 * <p>
 * Note for the next person: hooking {@code getAdjustedVolume(SoundInstance)} looks like the right place and is not - the
 * engine only calls it each tick for ticking sounds, and at {@code play} it uses the (float, category) overload, so a
 * mixin there changes nothing at all. That is what beta 27 shipped.
 */
@Mixin(SoundSystem.class)
public class SoundScaleMixin {

	@ModifyVariable(method = "play(Lnet/minecraft/client/sound/SoundInstance;)Lnet/minecraft/client/sound/SoundSystem$PlayResult;",
		at = @At("HEAD"), argsOnly = true)
	private SoundInstance rapbattle$scaleCrowd(SoundInstance sound) {
		if (sound instanceof ScaledSound) return sound;
		Identifier id = sound.getId();
		if (id == null || !"rapbattle".equals(id.getNamespace())) return sound;
		String path = id.getPath();
		boolean crowd = path.startsWith("crowd.") || path.startsWith("shout") || path.startsWith("solo.");
		if (!crowd) return sound;
		float volume = ClientConfig.get().crowdVolume;
		if (volume >= 1f) return sound;
		return new ScaledSound(sound, () -> ClientConfig.get().crowdVolume);
	}
}
