package dev.rapbattle.client;

import dev.rapbattle.RapBattle;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALCCapabilities;

/**
 * OpenAL capture — the backend that actually exists on Android, where Java Sound is not implemented at all.
 * <p>
 * It is opened defensively, because Android's audio input is fussy: 16 kHz mono may be refused outright, and phones
 * known to work only through OpenAL's stereo workaround (stereo input, downmixed here) are common. So the device is
 * tried at 16 / 48 / 44.1 kHz, mono then stereo, and whatever answers is converted to 16 kHz mono.
 * <p>
 * The device is opened and its function pointers are prepared on the capture thread (LWJGL keeps capabilities per
 * thread), so nothing here touches the game's own audio device.
 */
final class OpenAlCapture extends MicCapture {
	/** Why the last attempt failed, for the microphone check screen and the log. */
	static volatile String lastProblem;

	private long device;
	/** Keeps the capabilities instance alive; LWJGL keeps function pointers on it. */
	private ALCCapabilities caps;
	private int channels = 1;
	private float ratio = 1f;
	private double phase;
	private short[] samples = new short[8192];
	private volatile String problem = "";

	private OpenAlCapture() {
	}

	/** Must be called on the thread that will read from it. @return null when OpenAL cannot capture here. */
	static OpenAlCapture open() {
		int[][] attempts = {{16000, 1}, {16000, 2}, {48000, 1}, {48000, 2}, {44100, 1}, {44100, 2}};
		StringBuilder why = new StringBuilder();
		for (int[] attempt : attempts) {
			int rate = attempt[0], channelCount = attempt[1];
			OpenAlCapture capture = attempt(rate, channelCount, why);
			if (capture != null) return capture;
		}
		lastProblem = why.length() == 0 ? "no capture device" : why.toString();
		RapBattle.LOG.warn("[mic] OpenAL: {}", lastProblem);
		return null;
	}

	private static OpenAlCapture attempt(int rate, int channelCount, StringBuilder why) {
		OpenAlCapture capture = new OpenAlCapture();
		int format = channelCount == 2 ? AL10.AL_FORMAT_STEREO16 : AL10.AL_FORMAT_MONO16;
		try {
			capture.device = ALC11.alcCaptureOpenDevice((CharSequence) null, rate, format, rate / 10);
			int error = ALC10.alcGetError(0L);
			if (capture.device == 0L) {
				if (why.length() > 0) why.append(", ");
				why.append(rate).append(" Hz ").append(channelCount == 2 ? "stereo" : "mono").append(" (ALC ").append(error).append(')');
				return null;
			}
			// Sets the capabilities for THIS thread, which is the capture thread: the game's own audio is untouched.
			capture.caps = ALC.createCapabilities(capture.device);
			ALC11.alcCaptureStart(capture.device);
			capture.channels = channelCount;
			capture.ratio = rate / 16000f;
			capture.source = "OpenAL · " + rate / 1000 + " kHz " + (channelCount == 2 ? "stereo" : "mono");
			lastProblem = null;
			RapBattle.LOG.info("[mic] OpenAL capture open: {}", capture.source);
			return capture;
		} catch (Throwable t) {
			capture.close();
			if (why.length() > 0) why.append(", ");
			why.append(rate).append(" Hz ").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage());
			return null;
		}
	}

	@Override
	int read(byte[] buffer, int length) {
		if (device == 0L) return -1;
		try {
			// ALC counts frames, one frame holding every channel.
			int available = ALC11.alcGetInteger(device, ALC11.ALC_CAPTURE_SAMPLES);
			int framesWanted = Math.max(1, (int) Math.ceil(((length - (length % 2)) / 2) * ratio));
			int frames = Math.min(available, framesWanted);
			if (frames <= 0) return 0;
			int shorts = frames * channels;
			if (samples.length < shorts) samples = new short[shorts];
			ALC11.alcCaptureSamples(device, samples, frames);
			int out = 0;
			int framesOut = (length - (length % 2)) / 2;
			while (out < framesOut) {
				int srcFrame = (int) phase;
				if (srcFrame >= frames) break;
				int at = srcFrame * channels;
				int value = channels == 2 ? (samples[at] + samples[at + 1]) / 2 : samples[at];
				buffer[out * 2] = (byte) value;
				buffer[out * 2 + 1] = (byte) (value >> 8);
				out++;
				phase += ratio;
			}
			phase -= frames;
			if (phase < 0) phase = 0;
			return out * 2;
		} catch (Throwable t) {
			problem = String.valueOf(t.getMessage());
			RapBattle.LOG.warn("[mic] OpenAL read failed: {}", problem);
			close();
			return -1;
		}
	}

	@Override
	void close() {
		long d = device;
		device = 0L;
		if (d == 0L) return;
		try {
			ALC11.alcCaptureStop(d);
		} catch (Throwable ignored) {
		}
		try {
			ALC11.alcCaptureCloseDevice(d);
		} catch (Throwable ignored) {
		}
		caps = null;
	}
}
