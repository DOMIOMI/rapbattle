package dev.rapbattle.client;

import net.minecraft.client.resource.language.I18n;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Records the chosen microphone (sound settings) as 16 kHz mono 16-bit PCM and returns a WAV file.
 * <p>
 * The capture itself lives in {@link MicSource}: Java Sound first with the device and rate negotiated, OpenAL if that
 * gives nothing, and the gain from the sound settings applied to the samples, so the transcript hears what you hear.
 */
public final class MicRecorder {
	private MicSource source;
	private Thread thread;
	private final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
	private volatile boolean running;
	/** Peak level of the last read block, 0..1, for the HUD meter. */
	public volatile float level;

	/** @return null on success, or an error message (no microphone, access denied...). */
	public String start() {
		if (running) return null;
		ClientConfig cfg = ClientConfig.get();
		source = new MicSource(cfg.micDevice, cfg.micGainDb, cfg.micBackend, cfg.javaSoundDead);
		String error = source.start();
		if (error != null) {
			source = null;
			return I18n.translate(error);
		}
		running = true;
		final MicSource mic = source;
		thread = new Thread(() -> {
			byte[] buf = new byte[3200]; // 100 ms
			while (running) {
				int n = mic.read(buf, buf.length);
				if (n < 0) break; // no backend could record after all
				if (n == 0) {
					try { Thread.sleep(5); } catch (InterruptedException e) { break; }
					continue;
				}
				synchronized (pcm) { pcm.write(buf, 0, n); }
				level = mic.level;
			}
		}, "rapbattle-mic");
		thread.setDaemon(true);
		thread.start();
		return null;
	}

	/** Backend, device and rate actually in use, e.g. "Java Sound · Микрофон · 48 kHz". */
	public String source() {
		MicSource s = source;
		return s == null ? "" : s.source();
	}

	public boolean isRunning() { return running; }

	/** Stops recording and returns the WAV bytes (empty array if nothing was recorded). */
	public byte[] stop() {
		running = false;
		MicSource s = source;
		source = null;
		if (s != null) s.stop();
		if (thread != null) {
			try { thread.join(500); } catch (InterruptedException ignored) {}
			thread = null;
		}
		level = 0;
		byte[] data;
		synchronized (pcm) { data = pcm.toByteArray(); pcm.reset(); }
		return data.length == 0 ? new byte[0] : wav(data);
	}

	private static byte[] wav(byte[] pcm) {
		ByteBuffer b = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes()).putInt(36 + pcm.length).put("WAVE".getBytes());
		b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
			.putInt(16000).putInt(16000 * 2).putShort((short) 2).putShort((short) 16);
		b.put("data".getBytes()).putInt(pcm.length).put(pcm);
		return b.array();
	}
}
