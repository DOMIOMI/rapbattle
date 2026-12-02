package dev.rapbattle.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * The public OpenRouter catalogue (openrouter.ai/api/v1/models), used by the model picker: it shows live prices and
 * whether a model can honour the JSON schema the judge needs. No key is needed for this endpoint, and the list is
 * cached for ten minutes so opening the screen again does not hit the network.
 */
final class OpenRouterModels {
	private OpenRouterModels() {}

	/** One catalogue entry. Prices are dollars per million tokens. */
	record Entry(String id, String name, double promptPerM, double completionPerM, boolean schema) {
		boolean free() { return promptPerM <= 0 && completionPerM <= 0; }
	}

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
	private static final long TTL_MS = 10 * 60 * 1000L;

	private static volatile List<Entry> cache;
	private static volatile long fetchedAt;

	static CompletableFuture<List<Entry>> fetch() {
		return fetch(false);
	}

	static CompletableFuture<List<Entry>> fetch(boolean force) {
		List<Entry> c = cache;
		if (!force && c != null && System.currentTimeMillis() - fetchedAt < TTL_MS) {
			return CompletableFuture.completedFuture(c);
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				HttpRequest req = HttpRequest.newBuilder(URI.create("https://openrouter.ai/api/v1/models"))
					.timeout(Duration.ofSeconds(20))
					.header("Accept", "application/json")
					.header("X-Title", "Rap Battle (Minecraft mod)")
					.GET()
					.build();
				HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (resp.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + resp.statusCode());
				List<Entry> list = parse(resp.body());
				cache = list;
				fetchedAt = System.currentTimeMillis();
				return list;
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		});
	}

	/** Model with this id, or null. Uses the cache when it is warm. */
	static Entry find(String id) {
		List<Entry> c = cache;
		if (c == null || id == null) return null;
		for (Entry e : c) if (e.id().equals(id.trim())) return e;
		return null;
	}

	private static List<Entry> parse(String body) {
		JsonObject root = JsonParser.parseString(body).getAsJsonObject();
		List<Entry> list = new ArrayList<>();
		for (JsonElement el : root.getAsJsonArray("data")) {
			if (!el.isJsonObject()) continue;
			JsonObject m = el.getAsJsonObject();
			String id = str(m, "id");
			// Routers and batch-only endpoints cannot answer a single chat request in time, and "~" ids are aliases.
			if (id.isEmpty() || id.startsWith("~") || id.startsWith("openrouter/") || id.contains(":batch")) continue;
			// Chat models only: image and music endpoints answer in audio or pixels, not in verses.
			if (!chatOutput(m)) continue;
			boolean schema = false;
			for (JsonElement p : m.has("supported_parameters") ? m.getAsJsonArray("supported_parameters") : new com.google.gson.JsonArray()) {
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
		// Cheapest first: a battle is a few thousand tokens, so cheap models are what most players want to see.
		list.sort(Comparator.comparingDouble(Entry::promptPerM).thenComparingDouble(Entry::completionPerM).thenComparing(Entry::id));
		return List.copyOf(list);
	}

	/** True when the model answers in plain text (its output modalities are text, with no audio or images in them). */
	private static boolean chatOutput(JsonObject m) {
		if (!m.has("architecture") || !m.get("architecture").isJsonObject()) return true;
		JsonObject a = m.getAsJsonObject("architecture");
		if (!a.has("output_modalities") || !a.get("output_modalities").isJsonArray()) return true;
		boolean text = false;
		for (JsonElement el : a.getAsJsonArray("output_modalities")) {
			if (!el.isJsonPrimitive()) continue;
			String kind = el.getAsString();
			if ("audio".equals(kind) || "image".equals(kind)) return false;
			if ("text".equals(kind)) text = true;
		}
		return text;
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
		if (perMillion < 0.01) return String.format(java.util.Locale.ROOT, "%.3f", perMillion);
		if (perMillion < 1) return String.format(java.util.Locale.ROOT, "%.2f", perMillion);
		return String.format(java.util.Locale.ROOT, "%.1f", perMillion);
	}
}
