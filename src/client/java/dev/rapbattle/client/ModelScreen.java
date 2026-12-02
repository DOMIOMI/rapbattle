package dev.rapbattle.client;

import dev.rapbattle.RapConfig;
import dev.rapbattle.ai.Models;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CyclingButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Which model the mod's AI runs on: the verses the mob spits and the judge that scores yours.
 * <p>
 * Three ways to pick one — a shortcut list of well-known models, any id typed by hand (openrouter.ai/models), or the
 * live catalogue with prices. The choice is saved into config/rapbattle-server.json next to the key, because whoever
 * runs the world is the one paying for the tokens.
 */
public class ModelScreen extends Screen {
	private final Screen parent;
	private TextFieldWidget field;
	private Text message = Text.empty();
	private int messageColor = Ui.DIM;
	private int messageAt;
	private boolean gone;

	public ModelScreen(Screen parent) {
		super(Text.translatable("rapbattle.models.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		gone = false;
		RapConfig.load();
		String current = RapConfig.get().model();
		List<String> ids = Models.ids();
		int w = 300, x = width / 2 - w / 2;
		int bw = (w - 4) / 2;

		// Shortcuts. Cycling through them just fills the field, so a hand-edited id is never overwritten silently.
		addDrawableChild(CyclingButtonWidget.<String>builder(id -> Text.literal(Models.label(id)),
				ids.contains(current) ? current : ids.get(0))
			.values(ids)
			.build(x, 42, w, 20, Text.translatable("rapbattle.models.preset_label"), (b, v) -> field.setText(v)));

		field = new TextFieldWidget(textRenderer, x, 90, w, 18, Text.translatable("rapbattle.models.field"));
		field.setMaxLength(120);
		field.setText(current);
		field.setPlaceholder(Text.literal("vendor/model-id"));
		addDrawableChild(field);

		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.models.test"), b -> test())
			.dimensions(x, 114, bw, 20).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.models.browse"), b -> client.setScreen(new ModelListScreen(this)))
			.dimensions(x + bw + 4, 114, bw, 20).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.models.save"), b -> save())
			.dimensions(x, 138, bw, 20).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.models.back"), b -> close())
			.dimensions(x + bw + 4, 138, bw, 20).build());

		setInitialFocus(field);
	}

	/** Called by the catalogue screen when a model is clicked. */
	void setModel(String id) {
		if (field != null) field.setText(id);
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		super.render(ctx, mouseX, mouseY, delta);
		RapConfig cfg = RapConfig.get();
		String current = cfg.model();
		ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, 12, Ui.WHITE);

		Text now = Text.translatable("rapbattle.models.current", current);
		ctx.drawCenteredTextWithShadow(textRenderer, now, width / 2, 26, cfg.customModel() ? Ui.GREEN : Ui.DIM);

		String noteKey = Models.noteKey(current);
		Text note = noteKey != null ? Text.translatable(noteKey) : Text.translatable("rapbattle.models.note.custom");
		ctx.drawCenteredTextWithShadow(textRenderer, textRenderer.trimToWidth(note.getString(), 300), width / 2, 66, 0xFF9AA0B8);

		ctx.drawTextWithShadow(textRenderer, Text.translatable("rapbattle.models.field_label"), width / 2 - 150, 80, 0xFFB0B6CC);

		if (cfg.openRouterKey().isEmpty()) {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.models.no_key"), width / 2, 164, Ui.LOSS);
		} else {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.models.hint"), width / 2, 164, 0xFF9AA0B8);
		}

		if (!message.getString().isEmpty()) {
			int my = Math.max(178, messageAt);
			for (var line : textRenderer.wrapLines(message, 320)) {
				ctx.drawCenteredTextWithShadow(textRenderer, line, width / 2, my, messageColor);
				my += 10;
			}
		}
	}

	private void save() {
		String id = field.getText().trim();
		try {
			RapConfig.saveModel(id);
			say(Text.translatable("rapbattle.models.saved", RapConfig.get().model()), Ui.GREEN, 178);
			field.setText(RapConfig.get().model());
		} catch (Exception e) {
			say(Text.translatable("rapbattle.models.save_failed", String.valueOf(e.getMessage())), Ui.LOSS, 178);
		}
	}

	/** Asks the public catalogue whether this id exists, what it costs and whether it can honour a JSON schema. */
	private void test() {
		final String id = field.getText().trim();
		if (id.isEmpty()) {
			say(Text.translatable("rapbattle.models.test_unknown", "—"), Ui.YELLOW, 178);
			return;
		}
		say(Text.translatable("rapbattle.models.testing"), Ui.YELLOW, 178);
		final boolean hasKey = !RapConfig.get().openRouterKey().isEmpty();
		OpenRouterModels.fetch().thenAccept(list -> {
			OpenRouterModels.Entry found = null;
			for (OpenRouterModels.Entry e : list) if (e.id().equalsIgnoreCase(id)) { found = e; break; }
			final OpenRouterModels.Entry hit = found;
			client.execute(() -> {
				if (gone) return;
				if (hit == null) {
					say(Text.translatable("rapbattle.models.test_unknown", id), Ui.LOSS, 178);
					return;
				}
				String prices = Text.translatable("rapbattle.models.prices",
					OpenRouterModels.price(hit.promptPerM()), OpenRouterModels.price(hit.completionPerM())).getString();
				Text line = Text.translatable(hit.schema() ? "rapbattle.models.test_ok" : "rapbattle.models.test_no_schema",
					hit.name(), prices);
				// Without a key the model cannot answer at all; the line about the missing key is already on screen.
				say(line, !hasKey ? Ui.YELLOW : hit.schema() ? Ui.GREEN : Ui.YELLOW, 178);
			});
		}).exceptionally(ex -> {
			client.execute(() -> {
				if (!gone) say(Text.translatable("rapbattle.models.test_failed", rootMessage(ex)), Ui.LOSS, 178);
			});
			return null;
		});
	}

	private static String rootMessage(Throwable t) {
		Throwable c = t;
		while (c.getCause() != null && c.getCause() != c) c = c.getCause();
		return String.valueOf(c.getMessage());
	}

	private void say(Text text, int color, int y) {
		message = text;
		messageColor = color;
		messageAt = y;
	}

	/** The screen is gone: an answer from the catalogue must not touch widgets that no longer exist. */
	@Override
	public void removed() {
		gone = true;
		super.removed();
	}

	@Override
	public void close() {
		client.setScreen(parent);
	}
}
