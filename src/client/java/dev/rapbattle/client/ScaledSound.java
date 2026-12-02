package dev.rapbattle.client;

import net.minecraft.client.sound.Sound;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.client.sound.TickableSoundInstance;
import net.minecraft.client.sound.WeightedSoundSet;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;

import java.util.function.DoubleSupplier;

/**
 * Someone else's sound (the crowd, a shout, a solo - the server sends those, so the client cannot build them itself)
 * seen through the crowd slider.
 * <p>
 * It delegates everything to the sound the client made from the packet and only scales the volume, and it says it is
 * tickable so the engine keeps asking for that volume every tick: the slider is heard on a cheer that is already
 * playing, not just on the next one.
 */
public final class ScaledSound implements TickableSoundInstance {
	private final SoundInstance delegate;
	private final DoubleSupplier gain;

	public ScaledSound(SoundInstance delegate, DoubleSupplier gain) {
		this.delegate = delegate;
		this.gain = gain;
	}

	public SoundInstance delegate() {
		return delegate;
	}

	@Override
	public float getVolume() {
		double g = gain.getAsDouble();
		return (float) (delegate.getVolume() * Math.max(0.0, Math.min(1.0, g)));
	}

	@Override
	public boolean isDone() {
		return false;
	}

	@Override
	public void tick() {
		// The engine takes care of dropping us when the source stops; there is nothing to advance.
	}

	@Override
	public Identifier getId() {
		return delegate.getId();
	}

	@Override
	public WeightedSoundSet getSoundSet(SoundManager manager) {
		return delegate.getSoundSet(manager);
	}

	@Override
	public Sound getSound() {
		return delegate.getSound();
	}

	@Override
	public SoundCategory getCategory() {
		return delegate.getCategory();
	}

	@Override
	public boolean isRepeatable() {
		return delegate.isRepeatable();
	}

	@Override
	public boolean isRelative() {
		return delegate.isRelative();
	}

	@Override
	public int getRepeatDelay() {
		return delegate.getRepeatDelay();
	}

	@Override
	public float getPitch() {
		return delegate.getPitch();
	}

	@Override
	public double getX() {
		return delegate.getX();
	}

	@Override
	public double getY() {
		return delegate.getY();
	}

	@Override
	public double getZ() {
		return delegate.getZ();
	}

	@Override
	public SoundInstance.AttenuationType getAttenuationType() {
		return delegate.getAttenuationType();
	}

	@Override
	public boolean shouldAlwaysPlay() {
		return delegate.shouldAlwaysPlay();
	}

	@Override
	public boolean canPlay() {
		return delegate.canPlay();
	}

	@Override
	public String toString() {
		return "ScaledSound[" + delegate + "]";
	}
}
