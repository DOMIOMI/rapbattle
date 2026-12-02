package dev.rapbattle.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.rapbattle.RapConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Live model lists for the two services the mod talks to, so the model fields in the settings can be filled from a
 * list instead of from memory:
 * <ul>
 *   <li>{@link Provider#LLM} — the public OpenRouter catalogue (no key needed), with prices per million tokens and a
 *       flag for models that can honour the JSON schema the judge needs;</li>
 *   <li>{@link Provider#STT} — whatever speech-to-text server the player configured answers on {@code /models}.</li>
 * </ul>
 * Answers are cached for ten minutes, so reopening the list does not hit the network.
 */
final class ModelCatalogue {
	private ModelCatalogue() {}

	enum Provider { LLM, STT }

	/** One model. Prices are dollars per million tokens; STT servers usually report none. */
	record Entry(String id, String name, double promptPerM, double completionPerM, boolean schema) {
		boolean free() { return promptPerM <= 0 && completionPerM <= 0; }
	}

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
	private static final long TTL_MS = 10 * 60 * 1000L;

	private static List<Entry> llmCache;
	private static long llmAt;
	private static List<Entry> sttCache;
	private static long sttAt;
	private static String sttCacheFor = "";

	static CompletableFuture<List<Entry>> load(Provider provider) {
		return load(provider, false);
	}

	static CompletableFuture<List<Entry>> load(Provider provider, boolean force) {
		return provider == Provider.LLM ? llm(force) : stt(force);
	}

	private static CompletableFuture<List<Entry>> llm(boolean force) {
		if (!force && llmCache != null && System.currentTimeMillis() - llmAt < TTL_MS) {
			return CompletableFuture.completedFuture(llmCache);
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				String body = get("https://openrouter.ai/api/v1/models", "");
				List<Entry> list = parseLlm(body);
				llmCache = list;
				llmAt = System.currentTimeMillis();
				return list;
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		});
	}

	private static CompletableFuture<List<Entry>> stt(boolean force) {
		RapConfig cfg = RapConfig.get();
		String base = cfg.sttBaseUrl == null ? "" : cfg.sttBaseUrl.replaceAll("/+$", "");
		String key = cfg.sttKey();
		if (!force && sttCache != null && sttCacheFor.equals(base) && System.currentTimeMillis() - sttAt < TTL_MS) {
			return CompletableFuture.completedFuture(sttCache);
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				String body = get(base + "/models", key);
				List<Entry> list = parseStt(body);
				sttCache = list;
				sttAt = System.currentTimeMillis();
				sttCacheFor = base;
				return list;
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		});
	}

	private static String get(String url, String key) throws Exception {
		HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
			.timeout(Duration.ofSeconds(20))
			.header("Accept", "application/json")
			.header("X-Title", "Rap Battle (Minecraft mod)")
			.GET();
		if (key != null && !key.isBlank()) b.header("Authorization", "Bearer " + key.trim());
		HttpResponse<String> resp = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (resp.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + resp.statusCode());
		return resp.body();
	}

	/** OpenRouter catalogue: chat models only, cheapest first. */
	private static List<Entry> parseLlm(String body) {
		JsonObject root = JsonParser.parseString(body).getAsJsonObject();
		List<Entry> list = new ArrayList<>();
		for (JsonElement el : root.getAsJsonArray("data")) {
			if (!el.isJsonObject()) continue;
			JsonObject m = el.getAsJsonObject();
			String id = str(m, "id");
			// Routers and batch-only endpoints cannot answer a single chat request in time, "~" ids are aliases.
			if (id.isEmpty() || id.startsWith("~") || id.startsWith("openrouter/") || id.contains(":batch")) continue;
			// Chat models only: image and music endpoints answer in audio or pixels, not in verses.
			if (!chatOutput(m)) continue;
			boolean schema = false;
			for (JsonElement p : arr(m, "supported_parameters")) {
				if (p.isJsonPrimitive() && "structured_outputs".equals(p.getAsString())) {
					schema = true;
					break;
				}
			}
			double prompt = 0, completion = 0;
			if (m.has("pricing") && m.get("pricing").isJsonObject()) {
				JsonObject pr = m.getAsJsonObject("pricing");
				prompt = perMillion(str(pr, "prompt"));
				completion = perMillion(str(pr, "completion"));
			}
			String name = str(m, "name");
			list.add(new Entry(id, name.isEmpty() ? id : name, prompt, completion, schema));
		}
		// A battle is a few thousand tokens, so cheap models are what most players want to see first.
		list.sort(Comparator.comparingDouble(Entry::promptPerM).thenComparingDouble(Entry::completionPerM).thenComparing(Entry::id));
		return List.copyOf(list);
	}

	/** OpenAI-compatible /models: Groq, OpenAI, a local whisper server — all answer with a plain list of ids. */
	private static List<Entry> parseStt(String body) {
		JsonObject root = JsonParser.parseString(body).getAsJsonObject();
		List<Entry> list = new ArrayList<>();
		for (JsonElement el : arr(root, "data")) {
			if (!el.isJsonObject()) continue;
			JsonObject m = el.getAsJsonObject();
			String id = str(m, "id");
			if (id.isEmpty()) continue;
			list.add(new Entry(id, id, 0, 0, false));
		}
		list.sort(Comparator.comparing(Entry::id));
		return List.copyOf(list);
	}

	/** True when the model answers in plain text (its output modalities are text, with no audio or images in them). */
	private static boolean chatOutput(JsonObject m) {
		if (!m.has("architecture") || !m.get("architecture").isJsonObject()) return true;
		JsonObject a = m.getAsJsonObject("architecture");
		boolean text = false;
		for (JsonElement el : arr(a, "output_modalities")) {
			if (!el.isJsonPrimitive()) continue;
			String kind = el.getAsString();
			if ("audio".equals(kind) || "image".equals(kind)) return false;
			if ("text".equals(kind)) text = true;
		}
		return text || !a.has("output_modalities");
	}

	private static com.google.gson.JsonArray arr(JsonObject o, String key) {
		return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new com.google.gson.JsonArray();
	}

	private static String str(JsonObject o, String key) {
		if (!o.has(key) || o.get(key).isJsonNull()) return "";
		try {
			return o.get(key).getAsString();
		} catch (RuntimeException e) {
			return "";
		}
	}

	/** "$0.0000021" per token -> 0.0021 dollars per million tokens. */
	private static double perMillion(String perToken) {
		try {
			double v = Double.parseDouble(perToken.trim());
			return v <= 0 ? 0 : v * 1_000_000d;
		} catch (RuntimeException e) {
			return 0;
		}
	}

	/** "$0.02", "$0.002", "$0" — short price for a list row. */
	static String price(double perMillion) {
		if (perMillion <= 0) return "0";
		if (perMillion < 0.01) return String.format(Locale.ROOT, "%.3f", perMillion);
		if (perMillion < 1) return String.format(Locale.ROOT, "%.2f", perMillion);
		return String.format(Locale.ROOT, "%.1f", perMillion);
	}
}
