package dev.rapbattle.ai;

import dev.rapbattle.RapConfig;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A handful of well-known OpenRouter models, so the model picker can offer one-click shortcuts.
 * They are only shortcuts: the player may type any id from openrouter.ai/models, and the picker checks the
 * id against the live catalogue before saving. Prices change, so they are never hard-coded here.
 */
public final class Models {
	private Models() {}

	/** Model id -> lang key with a one-line note shown under the preset button. Order = order in the picker. */
	public static final Map<String, String> PRESETS = new LinkedHashMap<>();

	static {
		PRESETS.put(RapConfig.DEFAULT_MODEL, "rapbattle.models.note.default");
		PRESETS.put("deepseek/deepseek-v4.1-flash", "rapbattle.models.note.deepseek");
		PRESETS.put("qwen/qwen3.8-flash", "rapbattle.models.note.qwen");
		PRESETS.put("anthropic/claude-haiku-5.5", "rapbattle.models.note.haiku");
		PRESETS.put("openai/gpt-5.6-luna", "rapbattle.models.note.openai");
		PRESETS.put("anthropic/claude-sonnet-5.5", "rapbattle.models.note.sonnet");
		PRESETS.put("baidu/ernie-5.5-flash-preview:free", "rapbattle.models.note.free");
	}

	/** Preset ids in showcase order. */
	public static List<String> ids() { return List.copyOf(PRESETS.keySet()); }

	/** Lang key of the note for a preset id, or null for a hand-typed model. */
	public static String noteKey(String id) { return PRESETS.get(id); }

	/** "deepseek/deepseek-v4-flash" -> "DeepSeek V4 Flash": short label for buttons. */
	public static String label(String id) {
		if (id == null || id.isBlank()) return "";
		String s = id.startsWith("~") ? id.substring(1) : id;
		int slash = s.lastIndexOf('/');
		if (slash >= 0) s = s.substring(slash + 1);
		int colon = s.indexOf(':');
		String suffix = colon >= 0 ? s.substring(colon) : "";
		if (colon >= 0) s = s.substring(0, colon);
		StringBuilder out = new StringBuilder();
		for (String part : s.split("[-_]")) {
			if (part.isEmpty()) continue;
			if (!out.isEmpty()) out.append(' ');
			out.append(part.substring(0, 1).toUpperCase(Locale.ROOT)).append(part.substring(1));
		}
		return out + suffix;
	}
}
