package dev.rapbattle.client;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayList;
import java.util.List;

/**
 * Java Sound capture, but patient about it: the chosen device first, then every device that can record, and for each
 * one the rates it might like — 16 kHz first, then 48/44.1/32/22.05/11.025/8 kHz. Whatever the line ends up running at
 * is converted down to 16 kHz mono here, so a microphone that only does 48 kHz still feeds whisper.
 * <p>
 * This is where the old build broke: it demanded exactly 16 kHz mono from the default mixer, and a driver that does not
 * offer that combination was reported as "no microphone" (or, worse, handed over a silent line).
 */
final class JavaSoundCapture extends MicCapture {
	private static final int[] RATES = {16000, 48000, 44100, 32000, 22050, 11025, 8000};

	private final TargetDataLine line;
	private final int channels;
	private final float ratio;
	private final byte[] raw;
	private double phase;
	/** Bytes actually delivered since open: a line that stays at zero is dead even if it claims to be alive. */
	public volatile long delivered;

	private JavaSoundCapture(TargetDataLine line, String device, AudioFormat format) {
		this.line = line;
		this.channels = Math.max(1, format.getChannels());
		this.ratio = format.getSampleRate() / 16000f;
		this.raw = new byte[Math.max(4096, (int) Math.ceil(2400 * Math.max(1f, ratio)) * this.channels + 16)];
		this.source = "Java Sound · " + device + " · " + Math.round(format.getSampleRate() / 1000f) + " kHz";
	}

	/** @return an open line, or null when this machine has nothing Java Sound can record from. */
	static JavaSoundCapture open(String preferred) {
		for (String device : candidates(preferred)) {
			Mixer mixer = device.isBlank() ? null : AudioDevices.mixer(device);
			for (int rate : RATES) {
				TargetDataLine line = tryLine(mixer, rate);
				if (line != null) return new JavaSoundCapture(line, device.isBlank() ? "default" : device, line.getFormat());
			}
		}
		return null;
	}

	private static List<String> candidates(String preferred) {
		List<String> names = new ArrayList<>();
		if (preferred != null && !preferred.isBlank()) names.add(preferred.trim());
		names.add(""); // the system default first after the chosen device
		for (Mixer.Info info : AudioSystem.getMixerInfo()) {
			if (info.getName().startsWith("Port ")) continue;
			if (!names.contains(info.getName())) names.add(info.getName());
		}
		return names;
	}

	private static TargetDataLine tryLine(Mixer mixer, int rate) {
		for (int channels : new int[]{1, 2}) {
			try {
				AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
				DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
				if (mixer == null) {
					if (!AudioSystem.isLineSupported(info)) continue;
					TargetDataLine line = (TargetDataLine) AudioSystem.getLine(info);
					line.open(format, Math.max(1600, rate / 5 * channels));
					line.start();
					return line;
				}
				if (!mixer.isLineSupported(info)) continue;
				TargetDataLine line = (TargetDataLine) mixer.getLine(info);
				line.open(format, Math.max(1600, rate / 5 * channels));
				line.start();
				return line;
			} catch (Exception ignored) {
				// Device busy, or it refuses this format: try the next channel count / rate / device.
			}
		}
		return null;
	}

	@Override
	int read(byte[] buffer, int length) {
		// Never block: some lines (Android JVMs, virtual devices) open happily and then deliver nothing, and a blocking
		// read there would look exactly like a microphone that works but stays at zero.
		int available = 0;
		try {
			available = line.available();
		} catch (RuntimeException ignored) {
			return -1;
		}
		if (available <= 0) return 0;
		int framesOut = Math.max(1, (length - (length % 2)) / 2);
		int bytesRaw = ((int) Math.ceil(framesOut * ratio) + 16) * channels * 2;
		if (bytesRaw > raw.length) bytesRaw = raw.length;
		if (bytesRaw > available) bytesRaw = available - (available % (channels * 2));
		if (bytesRaw <= 0) return 0;
		int n = line.read(raw, 0, bytesRaw);
		int gotFrames = n / (channels * 2);
		if (gotFrames <= 0) return 0;
		delivered += n;
		int produced = 0;
		while (produced < framesOut) {
			int srcFrame = (int) phase;
			if (srcFrame >= gotFrames) break;
			int at = srcFrame * channels * 2;
			// Left channel only: a stereo microphone is still one voice, and whisper wants one channel.
			buffer[produced * 2] = raw[at];
			buffer[produced * 2 + 1] = raw[at + 1];
			produced++;
			phase += ratio;
		}
		phase -= gotFrames;
		if (phase < 0) phase = 0;
		return produced * 2;
	}

	@Override
	void close() {
		try {
			line.stop();
		} catch (RuntimeException ignored) {
		}
		try {
			line.close();
		} catch (RuntimeException ignored) {
		}
	}
}
