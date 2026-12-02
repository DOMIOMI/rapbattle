package dev.rapbattle.client;

/**
 * Somewhere to get 16 kHz mono 16-bit PCM from. Two backends implement it: Java Sound (the classic javax.sound line,
 * but with the device and the sample rate actually negotiated instead of demanded) and OpenAL capture (what Simple
 * Voice Chat records with, and the fallback when a driver hands Java Sound a dead line).
 */
abstract class MicCapture {
	/** Where the samples come from, shown in the microphone check: backend, device, rate. */
	volatile String source = "";

	/** Reads up to {@code length} bytes of 16 kHz mono s16le; 0 when nothing is ready yet, -1 when the microphone died. */
	abstract int read(byte[] buffer, int length);

	abstract void close();

	/** Every sample exactly zero: that is a muted device or a loopback line, not a quiet room (a room has noise). */
	static boolean digitalSilence(byte[] buf, int n) {
		for (int i = 0; i + 1 < n; i += 2) {
			if (buf[i] != 0 || buf[i + 1] != 0) return false;
		}
		return true;
	}
}
