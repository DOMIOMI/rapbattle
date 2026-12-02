package dev.rapbattle.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.rapbattle.Lang;
import dev.rapbattle.Audit;
import dev.rapbattle.RapBattle;
import dev.rapbattle.RapConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/** OpenRouter chat completions (OpenAI-compatible): lets the judge run on any model the player picks. */
final class OpenRouter {
	private OpenRouter() {}

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	static JsonObject ask(String system, String user, Map<String, Object> schema, long maxTokens) {
		return ask(system, user, schema, maxTokens, 0.8, Lang.RU);
	}

	static JsonObject ask(String system, String user, Map<String, Object> schema, long maxTokens, String lang) {
		return ask(system, user, schema, maxTokens, 0.8, lang);
	}

	static JsonObject ask(String system, String user, Map<String, Object> schema, long maxTokens, double temperature, String lang) {
		// First try the strict request: a JSON schema and only providers that honour it.
		JsonObject strict = send(body(system, user, schema, maxTokens, temperature, lang, true));
		if (strict != null) return strict;
		// The picked model may be one that does not do JSON schemas (a local model, an exotic endpoint). Ask again
		// plainly and let the prompt plus the lenient parser do the work, so a custom model still gets a chance.
		RapBattle.LOG.warn("Strict JSON mode failed for {}, retrying without a schema", RapConfig.get().model());
		return send(body(system, user, schema, maxTokens, temperature, lang, false));
	}

	private static JsonObject body(String system, String user, Map<String, Object> schema, long maxTokens,
								   double temperature, String lang, boolean strict) {
		RapConfig cfg = RapConfig.get();
		JsonObject body = new JsonObject();
		body.addProperty("model", cfg.model());
		body.addProperty("max_tokens", maxTokens);
		body.addProperty("temperature", temperature);
		JsonArray messages = new JsonArray();
		String jsonRule = Lang.isRu(lang)
			? "\nОтвечай только JSON-объектом по схеме, без пояснений и без ```."
			: "\nReply only with a JSON object matching the schema, with no explanations and no ```.";
		messages.add(msg("system", system + jsonRule));
		messages.add(msg("user", user));
		body.add("messages", messages);

		if (strict) {
			// Reasoning models (DeepSeek V4 etc.) otherwise spend the whole budget thinking: slow and no answer.
			JsonObject reasoning = new JsonObject();
			reasoning.addProperty("enabled", false);
			body.add("reasoning", reasoning);

			JsonObject jsonSchema = new JsonObject();
			jsonSchema.addProperty("name", "answer");
			jsonSchema.addProperty("strict", true);
			jsonSchema.add("schema", JsonParser.parseString(new com.google.gson.Gson().toJson(schema)));
			JsonObject format = new JsonObject();
			format.addProperty("type", "json_schema");
			format.add("json_schema", jsonSchema);
			body.add("response_format", format);
			// Only route to providers that actually honour the JSON schema.
			JsonObject provider = new JsonObject();
			provider.addProperty("require_parameters", true);
			body.add("provider", provider);
		} else {
			// Plain JSON mode: a weaker hint some providers still understand, and nothing that could make the
			// router answer "no provider supports these parameters".
			JsonObject format = new JsonObject();
			format.addProperty("type", "json_object");
			body.add("response_format", format);
		}
		return body;
	}

	private static JsonObject send(JsonObject body) {
		RapConfig cfg = RapConfig.get();
		long started = System.nanoTime();
		int messages = body.has("messages") ? body.getAsJsonArray("messages").size() : 0;
		Audit.log(Audit.AI, "запрос → openrouter · модель " + cfg.model() + " · сообщений " + messages
			+ " · схема " + (body.has("response_format") ? "да" : "нет"));
		try {
			HttpRequest req = HttpRequest.newBuilder(URI.create("https://openrouter.ai/api/v1/chat/completions"))
				.timeout(Duration.ofSeconds(60))
				.header("Authorization", "Bearer " + cfg.openRouterKey())
				.header("Content-Type", "application/json")
				.header("X-Title", "Rap Battle (Minecraft mod)")
				.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
				.build();
			HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			long ms = Math.max(1, (System.nanoTime() - started) / 1_000_000L);
			if (resp.statusCode() / 100 != 2) {
				Audit.log(Audit.AI, "ошибка HTTP " + resp.statusCode() + " · " + ms + " мс · " + resp.body());
				RapBattle.LOG.error("OpenRouter HTTP {} (model {}): {}", resp.statusCode(), cfg.model(), resp.body());
				return null;
			}
			JsonObject o = JsonParser.parseString(resp.body()).getAsJsonObject();
			JsonElement content = o.getAsJsonArray("choices").get(0).getAsJsonObject()
				.getAsJsonObject("message").get("content");
			if (content == null || content.isJsonNull()) {
				RapBattle.LOG.error("OpenRouter returned no content: {}", resp.body());
				return null;
			}
			Audit.log(Audit.AI, "ответ ← " + ms + " мс · " + content.getAsString().length() + " симв. · "
				+ shortText(content.getAsString()));
			return parseLenient(content.getAsString());
		} catch (Exception e) {
			Audit.log(Audit.AI, "сбой запроса: " + e);
			RapBattle.LOG.error("OpenRouter request failed", e);
			return null;
		}
	}

	/** Some models still wrap JSON in ```json fences or add text around it. */
	static JsonObject parseLenient(String text) {
		String t = text.trim();
		int start = t.indexOf('{'), end = t.lastIndexOf('}');
		if (start >= 0 && end > start) t = t.substring(start, end + 1);
		return JsonParser.parseString(t).getAsJsonObject();
	}

	/** The first words of an answer, for the journal: enough to recognise it, not the whole verse. */
	private static String shortText(String s) {
		String t = s.replaceAll("\\s+", " ").trim();
		return t.length() > 160 ? t.substring(0, 160) + "…" : t;
	}

	private static JsonObject msg(String role, String content) {
		JsonObject m = new JsonObject();
		m.addProperty("role", role);
		m.addProperty("content", content);
		return m;
	}
}
