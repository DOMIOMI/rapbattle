package dev.rapbattle.client;

import dev.rapbattle.RapConfig;
import dev.rapbattle.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.MutableText;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * API keys and the models they are spent on: see whether the keys are set, type new ones, and pick which model each
 * service should use. Everything here belongs to whoever runs the world, so it can be edited in single player (this
 * machine is the server) and from the main menu; on someone else's server the screen only says what that server has.
 * Keys are shown masked, models are shown as plain text, and nothing is sent anywhere except the services themselves
 * (the "Проверить" button and the arrow lists).
 */
public class KeysScreen extends Screen {
	private final Screen parent;
	private TextFieldWidget openRouter, groq, llmModel, sttModel;
	private boolean editable;
	private Text message = Text.empty();
	private int messageColor = 0xFFB0B6CC;
	/** Values picked from the arrow lists but not saved yet: they must survive the screen being re-initialised. */
	private String pendingLlm, pendingStt;

	private static Boolean remoteLlm, remoteStt;
	private static String remoteModel = "";

	private record Probe(Text text, boolean ok) {}

	public KeysScreen(Screen parent) {
		super(Text.translatable("rapbattle.keys.title"));
		this.parent = parent;
	}

	/** The server answered: are its keys set, and which model it runs on. */
	public static void serverStatus(boolean llm, boolean stt, String model) {
		remoteLlm = llm;
		remoteStt = stt;
		remoteModel = model == null ? "" : model;
	}

	@Override
	protected void init() {
		editable = client.world == null || client.isIntegratedServerRunning();
		if (editable) {
			RapConfig.load();
		} else {
			remoteLlm = null;
			remoteStt = null;
			ClientPlayNetworking.send(new Payloads.ActionC2S("{\"type\":\"keystatus\"}"));
		}
		RapConfig cfg = RapConfig.get();
		int w = 300, x = width / 2 - w / 2, arrow = 20, fw = w - arrow - 4;

		openRouter = keyField(x, 40, fw, "rapbattle.keys.openrouter_label");
		llmModel = modelField(x, 74, fw, "rapbattle.keys.model_llm",
			pendingLlm != null ? pendingLlm : cfg.model());
		pickButton(x + w - arrow, 74, arrow, ModelCatalogue.Provider.LLM, id -> {
			pendingLlm = id;
			llmModel.setText(id);
		});

		groq = keyField(x, 112, fw, "rapbattle.keys.groq_label");
		sttModel = modelField(x, 146, fw, "rapbattle.keys.model_stt",
			pendingStt != null ? pendingStt : cfg.sttModelOrDefault());
		pickButton(x + w - arrow, 146, arrow, ModelCatalogue.Provider.STT, id -> {
			pendingStt = id;
			sttModel.setText(id);
		});

		int bw = 96, by = height - 26;
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.keys.save"), b -> save()).dimensions(width / 2 - bw * 3 / 2 - 4, by, bw, 20).build())
			.active = editable;
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.keys.check"), b -> check()).dimensions(width / 2 - bw / 2, by, bw, 20).build())
			.active = editable;
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.keys.back"), b -> close()).dimensions(width / 2 + bw / 2 + 4, by, bw, 20).build());
	}

	/** A key field: masked as you type, empty means "keep the current key". */
	private TextFieldWidget keyField(int x, int y, int w, String labelKey) {
		TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 18, Text.translatable(labelKey)) {
			@Override
			protected MutableText getNarrationMessage() {
				return Text.translatable(labelKey);
			}
		};
		f.setMaxLength(300);
		f.setEditable(editable);
		f.setPlaceholder(Text.translatable(editable ? "rapbattle.keys.key_placeholder" : "rapbattle.keys.remote_readonly"));
		// Typed keys show as dots: nobody looking over your shoulder (or at your stream) sees them.
		f.addFormatter((text, start) -> OrderedText.styledForwardsVisitedString("•".repeat(text.length()), Style.EMPTY));
		addDrawableChild(f);
		return f;
	}

	/** A model field: plain text, prefilled with the model in use, still free to edit by hand. */
	private TextFieldWidget modelField(int x, int y, int w, String labelKey, String value) {
		TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 18, Text.translatable(labelKey)) {
			@Override
			protected MutableText getNarrationMessage() {
				return Text.translatable(labelKey);
			}
		};
		f.setMaxLength(160);
		f.setEditable(editable);
		f.setPlaceholder(Text.translatable("rapbattle.keys.model_placeholder"));
		f.setText(value == null ? "" : value);
		addDrawableChild(f);
		return f;
	}

	/** The arrow that unfolds the model list; picking a row writes straight into the field next to it. */
	private void pickButton(int x, int y, int w, ModelCatalogue.Provider provider, Consumer<String> set) {
		ButtonWidget b = addDrawableChild(ButtonWidget.builder(Text.literal("▾"), btn -> {
			String from = provider == ModelCatalogue.Provider.LLM ? llmModel.getText() : sttModel.getText();
			client.setScreen(new ModelPickerScreen(this, provider, from, set));
		}).dimensions(x, y, w, 18).tooltip(Tooltip.of(Text.translatable("rapbattle.keys.pick_model"))).build());
		b.active = editable;
	}

	private void save() {
		try {
			// Keys: blank means "keep". Models: blank means "back to the default", so they are passed as typed.
			RapConfig.save(blankToNull(openRouter.getText()), blankToNull(groq.getText()),
				llmModel.getText(), sttModel.getText());
			openRouter.setText("");
			groq.setText("");
			RapConfig cfg = RapConfig.get();
			llmModel.setText(cfg.model());
			sttModel.setText(cfg.sttModelOrDefault());
			pendingLlm = null;
			pendingStt = null;
			say(Text.translatable("rapbattle.keys.saved"), 0xFF7CF0A0);
		} catch (Exception e) {
			say(Text.translatable("rapbattle.keys.save_failed", e.getMessage()), 0xFFFF6060);
		}
	}

	private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }

	/** Asks each service whether the saved key works (only the services themselves see the key). */
	private void check() {
		RapConfig c = RapConfig.get();
		say(Text.translatable("rapbattle.keys.checking"), 0xFFFFD84A);
		CompletableFuture.supplyAsync(() -> {
			Probe or = c.openRouterKey().isEmpty() ? new Probe(Text.translatable("rapbattle.keys.no_key"), false)
				: ok("https://openrouter.ai/api/v1/key", c.openRouterKey());
			Probe gr = c.sttKey().isEmpty() ? new Probe(Text.translatable("rapbattle.keys.no_key"), false)
				: ok(c.sttBaseUrl.replaceAll("/+$", "") + "/models", c.sttKey());
			return new Probe(Text.translatable("rapbattle.keys.check_result", or.text(), gr.text()), or.ok() && gr.ok());
		}).thenAccept(r -> {
			dev.rapbattle.Audit.log(dev.rapbattle.Audit.PING, "проверка ключей: " + r.text().getString());
			client.execute(() -> say(r.text(), r.ok() ? 0xFF7CF0A0 : 0xFFFFB84A));
		});
	}

	private static Probe ok(String url, String key) {
		// The round trip is what the player feels as "ping", so it is measured around the request that checks the key.
		long started = System.nanoTime();
		try {
			HttpResponse<Void> resp = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build().send(
				HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + key).GET().build(),
				HttpResponse.BodyHandlers.discarding());
			int code = resp.statusCode();
			long ms = Math.max(1, (System.nanoTime() - started) / 1_000_000L);
			if (code / 100 == 2) return new Probe(Text.translatable("rapbattle.keys.ok_ms", ms), true);
			if (code == 401 || code == 403) return new Probe(Text.translatable("rapbattle.keys.rejected_ms", ms), false);
			return new Probe(Text.translatable("rapbattle.keys.http_error_ms", code, ms), false);
		} catch (Exception e) {
			return new Probe(Text.translatable("rapbattle.keys.no_connection"), false);
		}
	}

	private void say(Text text, int color) {
		message = text;
		messageColor = color;
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		super.render(ctx, mouseX, mouseY, delta);
		ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFFFF);
		int x = width / 2 - 150;
		RapConfig c = RapConfig.get();
		if (editable) {
			labelled(ctx, x, 30, "rapbattle.keys.openrouter_label", c.openRouterKey());
			labelled(ctx, x, 64, "rapbattle.keys.model_llm", null);
			labelled(ctx, x, 102, "rapbattle.keys.groq_label", c.sttKey());
			labelled(ctx, x, 136, "rapbattle.keys.model_stt", null);
			int ty = 168;
			for (var line : textRenderer.wrapLines(Text.translatable("rapbattle.keys.hint_local_short"), 300)) {
				ctx.drawTextWithShadow(textRenderer, line, x, ty, 0xFF9AA0B8);
				ty += 10;
			}
		} else {
			int ty = 30;
			for (var line : textRenderer.wrapLines(Text.translatable("rapbattle.keys.hint_remote"), 300)) {
				ctx.drawTextWithShadow(textRenderer, line, x, ty, 0xFFFFD84A);
				ty += 10;
			}
			remote(ctx, x, 74, Text.translatable("rapbattle.keys.remote_llm"), remoteLlm);
			remote(ctx, x, 90, Text.translatable("rapbattle.keys.remote_stt"), remoteStt);
			Text model = remoteModel.isEmpty() ? Text.translatable("rapbattle.keys.remote_asking", Text.translatable("rapbattle.keys.remote_model"))
				: Text.translatable("rapbattle.keys.remote_model_line", remoteModel);
			ctx.drawTextWithShadow(textRenderer, model, x, 106, remoteModel.isEmpty() ? 0xFFB0B6CC : 0xFF9AA0B8);
		}
		if (!message.getString().isEmpty()) {
			var lines = textRenderer.wrapLines(message, 320);
			int my = height - 38 - lines.size() * 10;
			for (var line : lines) {
				ctx.drawCenteredTextWithShadow(textRenderer, line, width / 2, my, messageColor);
				my += 10;
			}
		}
	}

	/** A caption above a field; when a key is given, its state is shown on the right of the same line. */
	private void labelled(DrawContext ctx, int x, int y, String labelKey, String key) {
		ctx.drawTextWithShadow(textRenderer, Text.translatable(labelKey), x, y, 0xFFB0B6CC);
		if (key == null) return;
		boolean set = !key.isEmpty();
		Text state = set ? Text.translatable("rapbattle.keys.status_set_short", RapConfig.mask(key))
			: Text.translatable("rapbattle.keys.status_unset_short");
		int w = textRenderer.getWidth(state);
		ctx.drawTextWithShadow(textRenderer, state, x + 300 - w, y, set ? 0xFF7CF0A0 : 0xFFFF8080);
	}

	private void remote(DrawContext ctx, int x, int y, Text name, Boolean set) {
		String key = set == null ? "rapbattle.keys.remote_asking" : set ? "rapbattle.keys.remote_yes" : "rapbattle.keys.remote_no";
		ctx.drawTextWithShadow(textRenderer, Text.translatable(key, name), x, y, set == null ? 0xFFB0B6CC : set ? 0xFF7CF0A0 : 0xFFFF8080);
	}

	@Override
	public void close() {
		client.setScreen(parent);
	}
}
