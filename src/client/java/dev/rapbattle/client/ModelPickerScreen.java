package dev.rapbattle.client;

import dev.rapbattle.RapConfig;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The list behind the arrow next to a model field: every model the service itself reports, with search and pages.
 * Clicking a row fills the field that opened the list; the field stays editable, so typing an id by hand still works.
 */
public class ModelPickerScreen extends Screen {
	private static final int ROWS = 7;

	private final Screen parent;
	private final ModelCatalogue.Provider provider;
	private final String current;
	private final Consumer<String> pick;
	private final List<ButtonWidget> rows = new ArrayList<>(ROWS);
	private TextFieldWidget search;
	private int page;
	private List<ModelCatalogue.Entry> all = List.of();
	private List<ModelCatalogue.Entry> visible = List.of();
	private boolean loading = true;
	private boolean gone;
	private boolean noKey;
	private String error = "";

	public ModelPickerScreen(Screen parent, ModelCatalogue.Provider provider, String current, Consumer<String> pick) {
		super(Text.translatable("rapbattle.pick.title", providerName(provider)));
		this.parent = parent;
		this.provider = provider;
		this.current = current == null ? "" : current;
		this.pick = pick;
	}

	private static String providerName(ModelCatalogue.Provider provider) {
		return provider == ModelCatalogue.Provider.LLM ? "OpenRouter" : "Groq";
	}

	@Override
	protected void init() {
		gone = false;
		int w = 300, x = width / 2 - w / 2;
		search = new TextFieldWidget(textRenderer, x, 24, w - 64, 18, Text.translatable("rapbattle.pick.search"));
		search.setMaxLength(60);
		search.setPlaceholder(Text.translatable("rapbattle.pick.search_hint"));
		addDrawableChild(search);
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.pick.refresh"), b -> load(true))
			.dimensions(x + w - 60, 24, 60, 18).build());

		// A fixed pool of rows: a page change just rewrites their labels, nothing is rebuilt while you type.
		for (int i = 0; i < ROWS; i++) {
			final int idx = i;
			ButtonWidget row = ButtonWidget.builder(Text.empty(), b -> choose(idx))
				.dimensions(x, 48 + i * 20, w, 18).build();
			rows.add(row);
			addDrawableChild(row);
		}

		int y = 48 + ROWS * 20 + 2;
		addDrawableChild(ButtonWidget.builder(Text.literal("◀"), b -> turn(-1)).dimensions(x, y, 22, 18).build());
		addDrawableChild(ButtonWidget.builder(Text.literal("▶"), b -> turn(1)).dimensions(x + 24, y, 22, 18).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.pick.back"), b -> close())
			.dimensions(x + w - 100, y, 100, 18).build());

		if (all.isEmpty()) load(false);
	}

	private void load(boolean force) {
		loading = true;
		error = "";
		noKey = provider == ModelCatalogue.Provider.STT && RapConfig.get().sttKey().isEmpty();
		if (noKey) {
			loading = false;
			return;
		}
		ModelCatalogue.load(provider, force).thenAccept(list -> client.execute(() -> {
			if (gone) return;
			all = list;
			loading = false;
		})).exceptionally(ex -> {
			client.execute(() -> {
				if (gone) return;
				Throwable c = ex;
				while (c.getCause() != null && c.getCause() != c) c = c.getCause();
				loading = false;
				error = String.valueOf(c.getMessage());
			});
			return null;
		});
	}

	private void refilter() {
		String q = search == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
		if (q.isEmpty()) {
			visible = all;
			return;
		}
		List<ModelCatalogue.Entry> out = new ArrayList<>();
		for (ModelCatalogue.Entry e : all) {
			if (e.id().toLowerCase(Locale.ROOT).contains(q) || e.name().toLowerCase(Locale.ROOT).contains(q)) out.add(e);
		}
		visible = out;
	}

	private int pages() { return Math.max(1, (visible.size() + ROWS - 1) / ROWS); }

	private void turn(int by) {
		refilter();
		page = Math.max(0, Math.min(pages() - 1, page + by));
	}

	private void choose(int row) {
		refilter();
		int i = page * ROWS + row;
		if (i < 0 || i >= visible.size()) return;
		pick.accept(visible.get(i).id());
		close();
	}

	/** Keeps the row buttons in step with the catalogue, the search box and the current page. */
	private void sync() {
		refilter();
		page = Math.max(0, Math.min(pages() - 1, page));
		for (int i = 0; i < ROWS; i++) {
			ButtonWidget b = rows.get(i);
			int idx = page * ROWS + i;
			if (idx >= visible.size()) {
				b.setMessage(Text.empty());
				b.active = false;
				continue;
			}
			b.active = true;
			b.setMessage(label(visible.get(idx)));
		}
	}

	private Text label(ModelCatalogue.Entry e) {
		String mark = e.id().equals(current) ? "• " : "";
		if (provider == ModelCatalogue.Provider.STT) return Text.literal(mark + textRenderer.trimToWidth(e.id(), 270));
		String price = e.free() ? Text.translatable("rapbattle.pick.free").getString()
			: "$" + ModelCatalogue.price(e.promptPerM()) + " / $" + ModelCatalogue.price(e.completionPerM());
		String name = textRenderer.trimToWidth(e.name(), 170);
		return Text.literal(mark + name + "  " + price + (e.schema() ? "  ✓" : ""));
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		sync();
		super.render(ctx, mouseX, mouseY, delta);
		ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, Ui.WHITE);
		int x = width / 2 - 150;

		if (noKey) {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.pick.no_key"), width / 2, 200, Ui.LOSS);
			return;
		}
		if (loading) {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.pick.loading"), width / 2, 200, Ui.YELLOW);
			return;
		}
		if (!error.isEmpty()) {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.pick.failed", error), width / 2, 200, Ui.LOSS);
			return;
		}
		if (visible.isEmpty()) {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.pick.empty"), width / 2, 200, Ui.YELLOW);
			return;
		}
		int pager = 48 + ROWS * 20 + 7;
		String counter = (page + 1) + " / " + pages() + "   ·   " + Text.translatable("rapbattle.pick.found", visible.size()).getString();
		ctx.drawTextWithShadow(textRenderer, Text.literal(counter), x + 54, pager, 0xFF9AA0B8);
		Text hint = Text.translatable(provider == ModelCatalogue.Provider.LLM ? "rapbattle.pick.hint_llm" : "rapbattle.pick.hint_stt");
		ctx.drawCenteredTextWithShadow(textRenderer, textRenderer.trimToWidth(hint.getString(), 320), width / 2, pager + 20, 0xFF9AA0B8);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (verticalAmount != 0) {
			turn(verticalAmount < 0 ? 1 : -1);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	/** The screen is gone: a late answer from the service must not touch widgets that no longer exist. */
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
