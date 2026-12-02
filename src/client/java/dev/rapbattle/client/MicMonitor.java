package dev.rapbattle.client;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;

/**
 * The microphone check: records from the chosen microphone through {@link MicSource}, plays it straight back to the
 * chosen speakers and keeps the current level for the meter. Everything runs outside Minecraft's sound engine, so the
 * game can stay silent (the check mutes it) while only your voice comes out of the speakers.
 */
final class MicMonitor {
	private MicSource source;
	private SourceDataLine out;
	private Thread thread;
	private volatile boolean running;
	/** Peak of the last block after the gain, 0..1. */
	public volatile float level;
	/** True when the speakers opened: without them the meter still works, there is just nothing to hear. */
	public volatile boolean audible;
	/** Set when no backend could record at all. */
	public volatile boolean failed;
	/** Backend, device and rate actually capturing. */
	public volatile String sourceName = "";

	/** @return null on success, or "langKey|detail" describing what went wrong. */
	public String start() {
		if (running) return null;
		running = true;
		// Opening a microphone means talking to a driver: on a phone that can take a second, so none of it happens on
		// the render thread. The screen shows "открываю микрофон…" until the first samples arrive.
		thread = new Thread(this::run, "rapbattle-mic-test");
		thread.setDaemon(true);
		thread.start();
		return null;
	}

	private void run() {
		ClientConfig cfg = ClientConfig.get();
		MicSource mic = new MicSource(cfg.micDevice, cfg.micGainDb, cfg.micBackend, cfg.javaSoundDead);
		source = mic;
		String error = mic.start();
		if (error != null) {
			failed = true;
			errorKey = error;
			source = null;
			return;
		}
		openSpeakers(cfg.speakerDevice);
		byte[] buf = new byte[2400]; // 75 ms: the meter reacts fast, the monitor stays smooth
		while (running) {
			MicSource s = source;
			if (s == null) break;
			int n = s.read(buf, buf.length);
			if (n < 0) {
				failed = true;
				break;
			}
			if (n == 0) {
				try { Thread.sleep(5); } catch (InterruptedException e) { break; }
				continue;
			}
			level = s.level;
			sourceName = s.source();
			SourceDataLine line = out;
			if (line != null) {
				byte[] converted = resample(buf, n, line.getFormat().getSampleRate());
				try {
					line.write(converted, 0, converted.length);
				} catch (RuntimeException e) {
					audible = false;
					out = null;
				}
			}
		}
	}

	/** Lang key of the failure, if the microphone could not be opened at all. */
	public volatile String errorKey = "";

	/** Best effort: without working speakers the check still shows the level. */
	private void openSpeakers(String device) {
		Mixer speakers = AudioDevices.mixer(device);
		for (int rate : AudioDevices.OUTPUT_RATES) {
			AudioFormat format = AudioDevices.outputFormat(rate);
			DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
			try {
				if (speakers != null && !speakers.isLineSupported(info)) continue;
				SourceDataLine line = speakers == null
					? (AudioSystem.isLineSupported(info) ? (SourceDataLine) AudioSystem.getLine(info) : null)
					: (SourceDataLine) speakers.getLine(info);
				if (line == null) continue;
				line.open(format, rate / 10 * 2); // 100 ms: low latency without crackling
				line.start();
				out = line;
				audible = true;
				return;
			} catch (Exception ignored) {
				// Try the next rate, and finally give up on sound and keep only the meter.
			}
		}
		out = null;
		audible = false;
	}

	/** Nearest-neighbour rate conversion: good enough to hear yourself, cheap enough to run every frame. */
	private static byte[] resample(byte[] src, int n, float outRate) {
		int samples = n / 2;
		if (outRate == 16000f || samples == 0) {
			byte[] copy = new byte[samples * 2];
			System.arraycopy(src, 0, copy, 0, copy.length);
			return copy;
		}
		float ratio = outRate / 16000f;
		int outSamples = Math.max(1, Math.round(samples * ratio));
		byte[] dst = new byte[outSamples * 2];
		for (int i = 0; i < outSamples; i++) {
			int srcIndex = Math.min(samples - 1, (int) (i / ratio));
			dst[i * 2] = src[srcIndex * 2];
			dst[i * 2 + 1] = src[srcIndex * 2 + 1];
		}
		return dst;
	}

	public boolean isRunning() { return running; }

	public String source() { return sourceName; }

	/** Technical detail for the screen: which backend, which device, or why OpenAL refused. */
	public String diagKey() {
		MicSource s = source;
		return s == null ? "" : s.diagKey;
	}

	public String diagArg() {
		MicSource s = source;
		return s == null ? "" : s.diagArg;
	}

	public boolean isFailed() { return failed; }

	public void stop() {
		running = false;
		MicSource s = source;
		source = null;
		if (s != null) s.stop();
		if (out != null) {
			try { out.stop(); } catch (RuntimeException ignored) {}
			try { out.close(); } catch (RuntimeException ignored) {}
			out = null;
		}
		if (thread != null) {
			try { thread.join(400); } catch (InterruptedException ignored) {}
			thread = null;
		}
		level = 0;
		audible = false;
	}
}
