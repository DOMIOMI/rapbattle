package dev.rapbattle.client;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayList;
import java.util.List;

/**
 * The microphones and speakers the JVM can see, and the gain maths for the microphone.
 * <p>
 * Names come from Java Sound mixer info, so they are exactly what the OS reports ("Микрофон (Realtek Audio)", "default",
 * "USB PnP Sound Device"...). An empty name means "whatever the system picks", which is what the mod used before this
 * screen existed.
 */
final class AudioDevices {
	private AudioDevices() {}

	/** What the mod records and what whisper wants: 16 kHz mono 16-bit. */
	static final AudioFormat MIC_FORMAT = new AudioFormat(16000f, 16, 1, true, false);
	/** Empty name = system default. */
	static final String DEFAULT = "";

	/** Rates the monitor tries to open the speakers with, best first. */
	static final int[] OUTPUT_RATES = {48000, 44100, 16000};
	/** Rates a microphone may run at; anything here is converted down to 16 kHz for whisper. */
	static final int[] INPUT_RATES = {16000, 48000, 44100, 32000, 22050, 11025, 8000};

	static List<String> inputs() {
		return mixers(true);
	}

	static List<String> outputs() {
		return mixers(false);
	}

	private static List<String> mixers(boolean input) {
		List<String> out = new ArrayList<>();
		for (Mixer.Info info : AudioSystem.getMixerInfo()) {
			// "Port ..." devices are raw hardware ports: they never open through Java Sound and only confuse the list.
			if (info.getName().startsWith("Port ")) continue;
			Mixer mixer;
			try {
				mixer = AudioSystem.getMixer(info);
			} catch (RuntimeException e) {
				continue;
			}
			if (supports(mixer, input)) out.add(info.getName());
		}
		return out;
	}

	private static boolean supports(Mixer mixer, boolean input) {
		try {
			if (input) {
				// A device that will not do 16 kHz is still a usable microphone: the rate is negotiated when opening.
				for (int rate : INPUT_RATES) {
					if (mixer.isLineSupported(new DataLine.Info(TargetDataLine.class, new AudioFormat(rate, 16, 1, true, false)))
						|| mixer.isLineSupported(new DataLine.Info(TargetDataLine.class, new AudioFormat(rate, 16, 2, true, false)))) {
						return true;
					}
				}
				return false;
			}
			for (int rate : OUTPUT_RATES) {
				if (mixer.isLineSupported(new DataLine.Info(SourceDataLine.class, outputFormat(rate)))) return true;
			}
		} catch (RuntimeException e) {
			// A driver that throws while being asked is not a device we want to offer.
		}
		return false;
	}

	/** The mixer with this name, or null for "system default" / a device that has gone away. Callers check what it can do. */
	static Mixer mixer(String name) {
		if (name == null || name.isBlank()) return null;
		for (Mixer.Info info : AudioSystem.getMixerInfo()) {
			if (!info.getName().equals(name.trim())) continue;
			try {
				return AudioSystem.getMixer(info);
			} catch (RuntimeException e) {
				return null;
			}
		}
		return null;
	}

	static AudioFormat outputFormat(int rate) {
		return new AudioFormat(rate, 16, 1, true, false);
	}

	/** -10 dB .. +10 dB as a multiplier. */
	static float gain(int db) {
		int d = Math.max(-10, Math.min(10, db));
		return (float) Math.pow(10.0, d / 20.0);
	}

	/** Scales 16-bit little-endian samples in {@code buf[0..n)} in place, clipping instead of wrapping. */
	static void applyGain(byte[] buf, int n, float gain) {
		if (gain == 1f) return;
		for (int i = 0; i + 1 < n; i += 2) {
			int s = (short) ((buf[i] & 0xff) | (buf[i + 1] << 8));
			int v = Math.round(s * gain);
			if (v > 32767) v = 32767;
			if (v < -32768) v = -32768;
			buf[i] = (byte) v;
			buf[i + 1] = (byte) (v >> 8);
		}
	}

	/** Peak of 16-bit samples in {@code buf[0..n)}, 0..1. */
	static float peak(byte[] buf, int n) {
		int peak = 0;
		for (int i = 0; i + 1 < n; i += 2) {
			int v = Math.abs((short) ((buf[i] & 0xff) | (buf[i + 1] << 8)));
			if (v > peak) peak = v;
		}
		return peak / 32768f;
	}
}
