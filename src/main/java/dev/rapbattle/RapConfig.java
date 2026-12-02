package dev.rapbattle;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/**
 * Server settings, stored in config/rapbattle-server.json.
 *
 * The file (and the API keys in it) is created only when a server starts on this machine: a dedicated server,
 * or your own world in singleplayer / LAN. A friend who only joins your server never gets it, so sharing the
 * game folder cannot leak keys. Player-side settings live in {@code ClientConfig} (config/rapbattle.json).
 */
public class RapConfig {

	/** OpenRouter key. Empty = read OPENROUTER_API_KEY env var. */
	public String openRouterApiKey = "";
	/** Any OpenRouter model id. The default rhymes best of the fast models; a battle costs about half a cent. */
	public String openRouterModel = DEFAULT_MODEL;


	/** OpenAI-compatible speech-to-text endpoint (Groq, OpenAI, local whisper server...). */
	public String sttBaseUrl = "https://api.groq.com/openai/v1";
	/** Empty = read RAPBATTLE_STT_KEY env var. */
	public String sttApiKey = "";
	public String sttModel = DEFAULT_STT_MODEL;
	/** Fallback/override STT language code; battles pass their own language ("ru" or "en") unless a custom code is set here. */
	public String sttLanguage = "ru";

	/** Seconds the lobby stays open for friends to join (bosses get double). */
	public int lobbySeconds = 10;
	public double inviteRadius = 24.0;
	/** Players this close who did not join hear the beat and see the result. */
	public double spectatorRadius = 32.0;
	/** Old behaviour: an empty-hand hit starts the battle at once, without the rap/fight choice. */
	public boolean skipChoice = false;
	/** Mobs refuse players dressed below their rank. */
	public boolean dressCode = true;
	/** Choosing to fight instead of rapping makes the mob's kin nearby attack you. */
	public boolean kinRevenge = true;
	/** Losing to a boss kills the whole team. */
	public boolean bossLossKills = true;
	/** Hostile mobs shout a line in a speech bubble when they go for a player. */
	public boolean aggroLines = true;
	/** Judge and mobs may swear (as in the reference video). */
	public boolean allowSwearing = true;
	/** Multiplier for all rank tempos (1.0 = as designed). */
	public double tempoScale = 1.0;
	/** Progression gates mode: "soft" (default), "strict", or "off". */
	public String progression = "soft";

	public dev.rapbattle.battle.ProgressionRules.Mode progressionMode() {
		return dev.rapbattle.battle.ProgressionRules.Mode.parse(progression);
	}

	public static final String DEFAULT_MODEL = "google/gemini-3-flash-preview";
	/** Speech-to-text model a fresh install starts with (Groq's whisper). */
	public static final String DEFAULT_STT_MODEL = "whisper-large-v3";
	/** Earlier defaults: a config that still holds one of these was never changed by hand, so it follows the new default. */
	static final Set<String> OLD_DEFAULT_MODELS = Set.of("deepseek/deepseek-v4-flash");

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Set<String> SERVER_FIELDS = Set.of(
		"openRouterApiKey", "openRouterModel",
		"sttBaseUrl", "sttApiKey", "sttModel", "sttLanguage", "inviteRadius", "allowSwearing", "requireEmptyHand",
		"bpm", "linesSolo", "linesPerPlayerCoop", "mobLines");
	private static volatile RapConfig instance = new RapConfig();

	public static RapConfig get() { return instance; }

	/** Called when a server starts on this machine. Creates the file and moves keys out of the old shared file. */
	public static void load() {
		Path dir = FabricLoader.getInstance().getConfigDir();
		Path path = dir.resolve("rapbattle-server.json");
		Path legacy = dir.resolve("rapbattle.json");
		try {
			JsonObject merged = new JsonObject();
			// Version 0.1 kept keys in config/rapbattle.json; carry them over once, then strip them from there.
			JsonObject old = null;
			boolean touched = false;
			if (Files.exists(legacy)) {
				old = JsonParser.parseString(Files.readString(legacy, StandardCharsets.UTF_8)).getAsJsonObject();
				for (String f : SERVER_FIELDS) {
					if (old.has(f)) {
						merged.add(f, old.get(f));
						old.remove(f);
						touched = true;
					}
				}
			}
			if (Files.exists(path)) {
				JsonObject cur = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
				for (var e : cur.entrySet()) {
					JsonElement prev = merged.get(e.getKey());
					// Never overwrite a migrated key with an empty one.
					boolean emptyString = e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()
						&& e.getValue().getAsString().isBlank();
					if (prev == null || !emptyString) merged.add(e.getKey(), e.getValue());
				}
			}
			RapConfig c = GSON.fromJson(merged, RapConfig.class);
			if (c != null) {
				if (c.openRouterModel == null || c.openRouterModel.isBlank() || OLD_DEFAULT_MODELS.contains(c.openRouterModel.trim())) {
					c.openRouterModel = DEFAULT_MODEL;
				}
				instance = c;
			}
			// Write the new file first; only then strip the keys from the old one, so they can never get lost.
			Files.writeString(path, GSON.toJson(instance), StandardCharsets.UTF_8);
			if (touched) {
				Files.writeString(legacy, GSON.toJson(old), StandardCharsets.UTF_8);
				RapBattle.LOG.info("Moved server settings and API keys from rapbattle.json to rapbattle-server.json");
			}
		} catch (IOException | RuntimeException e) {
			RapBattle.LOG.error("Failed to load config/rapbattle-server.json, using defaults", e);
		}
	}

	/**
	 * Saves API keys and models (null = leave as is, "" = remove / back to the default) into
	 * config/rapbattle-server.json and reloads it.
	 * Used by the settings screen in single player, where this machine is the server.
	 */
	public static synchronized void save(String openRouter, String stt, String openRouterModel, String sttModel)
		throws IOException {
		load();
		RapConfig next = GSON.fromJson(GSON.toJson(instance), RapConfig.class);
		if (openRouter != null) next.openRouterApiKey = openRouter.trim();
		if (stt != null) next.sttApiKey = stt.trim();
		if (openRouterModel != null) {
			String m = openRouterModel.trim();
			next.openRouterModel = m.isEmpty() ? DEFAULT_MODEL : m;
		}
		if (sttModel != null) {
			String m = sttModel.trim();
			next.sttModel = m.isEmpty() ? DEFAULT_STT_MODEL : m;
		}
		instance = next;
		Path path = FabricLoader.getInstance().getConfigDir().resolve("rapbattle-server.json");
		Files.writeString(path, GSON.toJson(next), StandardCharsets.UTF_8);
	}

	/** Shows a key as "введён (…a1b2)" without revealing it. */
	public static String mask(String key) {
		if (key == null || key.isBlank()) return "";
		String k = key.trim();
		return "…" + k.substring(Math.max(0, k.length() - 4));
	}

	/** The model actually used: whatever the player picked, or the default when that setting is blank. */
	public String model() {
		return openRouterModel == null || openRouterModel.isBlank() ? DEFAULT_MODEL : openRouterModel.trim();
	}

	/** The speech-to-text model actually used, or the default when that setting is blank. */
	public String sttModelOrDefault() {
		return sttModel == null || sttModel.isBlank() ? DEFAULT_STT_MODEL : sttModel.trim();
	}

	public String openRouterKey() { return keyOrEnv(openRouterApiKey, "OPENROUTER_API_KEY"); }

	public String sttKey() { return keyOrEnv(sttApiKey, "RAPBATTLE_STT_KEY"); }

	private static String keyOrEnv(String key, String env) {
		if (key != null && !key.isBlank()) return key.trim();
		String v = System.getenv(env);
		return v == null ? "" : v.trim();
	}

	public boolean hasLlm() { return !openRouterKey().isEmpty(); }
}
