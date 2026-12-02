package dev.rapbattle;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The journal of everything the mod does outside the world: the speech-to-text request and what came back, the answer
 * of the language model, the key check with its round trip, the outgoing address, the microphone.
 * <p>
 * Lines are appended to {@code config/rapbattle/audit.log} the moment they happen and the last few hundred are kept in
 * memory for the "Аудит" page of the settings, so the history survives a restart and can be saved out as a file.
 */
public final class Audit {
	private Audit() {}

	/** One line of the journal: when, what kind of thing, and the text itself. */
	public record Entry(long at, String kind, String text) {}

	public static final String STT = "STT", AI = "AI", PING = "PING", NET = "NET", MIC = "MIC", SET = "SET";

	private static final int MAX = 800;
	private static final long ROTATE_BYTES = 1_500_000L;
	private static final List<Entry> MEM = Collections.synchronizedList(new ArrayList<>());
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	private static boolean loaded;
	private static volatile boolean ipAsked;

	public static synchronized void log(String kind, String text) {
		if (text == null) return;
		String line = oneLine(text);
		long now = System.currentTimeMillis();
		load();
		MEM.add(new Entry(now, kind, line));
		while (MEM.size() > MAX) MEM.remove(0);
		append(kind, now, line);
	}

	/** The journal, oldest first. Reads the file the first time, so a previous session is still there. */
	public static synchronized List<Entry> entries() {
		load();
		synchronized (MEM) {
			return List.copyOf(MEM);
		}
	}

	/** Where the journal lives; shown on the page so the file can be found without guessing. */
	public static Path file() {
		return dir().resolve("audit.log");
	}

	/** Writes the whole journal as it is in memory to a new file and returns the path. */
	public static synchronized Path saveCopy() throws IOException {
		load();
		Files.createDirectories(dir());
		Path out = dir().resolve("audit-" + DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
			.format(Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault())) + ".log");
		StringBuilder sb = new StringBuilder();
		sb.append("# rapbattle journal, saved ").append(stamp(System.currentTimeMillis())).append('\n');
		synchronized (MEM) {
			for (Entry e : MEM) sb.append(stamp(e.at())).append(' ').append(e.kind()).append('\t').append(e.text()).append('\n');
		}
		Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
		return out;
	}

	public static synchronized void clear() {
		MEM.clear();
		loaded = true;
		try {
			Files.createDirectories(dir());
			Files.writeString(file(), "", StandardCharsets.UTF_8);
		} catch (IOException ignored) {
			// The journal stays in memory for this session.
		}
	}

	/** Asks the web what address we go out from, once per session, and writes it to the journal. */
	public static void probeOutgoingIp() {
		if (ipAsked) return;
		ipAsked = true;
		Thread t = new Thread(() -> {
			try {
				java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder()
					.connectTimeout(java.time.Duration.ofSeconds(6)).build();
				java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(
						java.net.URI.create("https://api.ipify.org"))
					.timeout(java.time.Duration.ofSeconds(8)).GET().build();
				String ip = http.send(req, java.net.http.HttpResponse.BodyHandlers.ofString()).body().trim();
				log(NET, "исходящий IP: " + (ip.isEmpty() ? "(пусто)" : ip));
			} catch (Exception e) {
				log(NET, "исходящий IP не узнать: " + e);
			}
		}, "rapbattle-ip");
		t.setDaemon(true);
		t.start();
	}

	/** "12:04:31" for the page. */
	public static String time(long at) {
		return TIME.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
	}

	public static String stamp(long at) {
		return STAMP.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
	}

	private static Path dir() {
		return FabricLoader.getInstance().getConfigDir().resolve("rapbattle");
	}

	/** Reads the tail of the file once per session, so opening the settings does not start with an empty page. */
	private static void load() {
		if (loaded) return;
		loaded = true;
		Path f = file();
		try {
			if (!Files.exists(f)) return;
			List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
			int from = Math.max(0, lines.size() - MAX);
			for (int i = from; i < lines.size(); i++) {
				String raw = lines.get(i);
				if (raw.isBlank() || raw.startsWith("#")) continue;
				// [2026-12-02 12:00:00] KIND\ttext
				int close = raw.indexOf(']');
				int tab = raw.indexOf('\t');
				if (close < 0 || tab < close) continue;
				String kind = raw.substring(close + 2, tab).trim();
				String text = raw.substring(tab + 1);
				long at = System.currentTimeMillis();
				try {
					at = java.time.LocalDateTime.parse(raw.substring(raw.indexOf('[') + 1, close), STAMP)
						.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
				} catch (RuntimeException ignored) {
					// A line with a broken stamp still belongs to the journal; it just gets "now".
				}
				MEM.add(new Entry(at, kind, text));
			}
		} catch (IOException | RuntimeException ignored) {
			// No history: the page simply starts with this session.
		}
	}

	private static void append(String kind, long at, String text) {
		try {
			Files.createDirectories(dir());
			Path f = file();
			if (Files.exists(f) && Files.size(f) > ROTATE_BYTES) {
				Path old = dir().resolve("audit.log.1");
				Files.deleteIfExists(old);
				Files.move(f, old);
			}
			Files.writeString(f, "[" + stamp(at) + "] " + kind + "\t" + text + "\n", StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException ignored) {
			// The journal still lives in memory for this session.
		}
	}

	private static String oneLine(String text) {
		String t = text.replace('\r', ' ').replace('\n', ' ').trim();
		return t.length() > 400 ? t.substring(0, 400) + "…" : t;
	}
}
