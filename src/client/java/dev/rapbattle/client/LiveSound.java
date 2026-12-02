package dev.rapbattle.client;

import net.minecraft.client.sound.AbstractSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.TickableSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;

import java.util.function.DoubleSupplier;

/**
 * One of the mod's own sounds whose loudness is read from the settings on every tick instead of being frozen when the
 * sound is created.
 * <p>
 * This is the whole trick behind a slider that works in the middle of a round: the sound engine keeps a list of
 * "tickable" sounds and, for those only, asks for the volume again every tick and pushes it to OpenAL. An ordinary
 * {@code PositionedSoundInstance} is asked once, at the moment it starts, so its volume could only change on the next
 * loop - which is exactly what the beta 27 build did.
 */
public final class LiveSound extends AbstractSoundInstance implements TickableSoundInstance {
	/** 1 = take the volume from {@link #volume}, which is what the engine set; the supplier scales it. */
	private final DoubleSupplier gain;
	private boolean done;

	public LiveSound(Identifier id, SoundCategory category, float pitch, DoubleSupplier gain) {
		super(id, category, SoundInstance.createRandom());
		this.gain = gain;
		this.volume = 1f;
		this.pitch = pitch;
		this.relative = true;
		this.attenuationType = SoundInstance.AttenuationType.NONE;
		this.repeat = false;
		this.repeatDelay = 0;
	}

	@Override
	public float getVolume() {
		double g = gain.getAsDouble();
		return (float) (volume * Math.max(0.0, Math.min(1.0, g)));
	}

	/** Start even at zero, so that raising the slider mid-loop is heard instead of waiting for the next loop. */
	@Override
	public boolean shouldAlwaysPlay() {
		return true;
	}

	@Override
	public boolean isDone() {
		return done;
	}

	@Override
	public void tick() {
		// Nothing to advance: the engine only needs us in its ticking list to re-read getVolume().
	}

	public void finish() {
		done = true;
	}
}
