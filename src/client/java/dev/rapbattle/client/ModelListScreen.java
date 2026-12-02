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

/**
 * The live OpenRouter catalogue: every model that can answer a chat request, cheapest first, with the price per
 * million tokens. Click one and it lands in the model field — the point is that a player is not limited to the
 * models this mod ships shortcuts for.
 */
public class ModelListScreen extends Screen {
	private static final int ROWS = 7;

	private final ModelScreen parent;
	private final List<ButtonWidget> rows = new ArrayList<>(ROWS);
	private TextFieldWidget search;
	private int page;
	private List<OpenRouterModels.Entry> all = List.of();
	private List<OpenRouterModels.Entry> visible = List.of();
	private boolean loading = true;
	private boolean gone;
	private String error = "";

	public ModelListScreen(ModelScreen parent) {
		super(Text.translatable("rapbattle.models.list_title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		gone = false;
		int w = 300, x = width / 2 - w / 2;
		search = new TextFieldWidget(textRenderer, x, 24, w - 64, 18, Text.translatable("rapbattle.models.search"));
		search.setMaxLength(60);
		search.setPlaceholder(Text.translatable("rapbattle.models.search_hint"));
		addDrawableChild(search);
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.models.refresh"), b -> load(true))
			.dimensions(x + w - 60, 24, 60, 18).build());

		// A fixed pool of row buttons: the page just rewrites their labels, so nothing is rebuilt while you type.
		for (int i = 0; i < ROWS; i++) {
			final int idx = i;
			ButtonWidget row = ButtonWidget.builder(Text.empty(), b -> pick(idx))
				.dimensions(x, 48 + i * 20, w, 18).build();
			rows.add(row);
			addDrawableChild(row);
		}

		int y = 48 + ROWS * 20 + 2;
		addDrawableChild(ButtonWidget.builder(Text.literal("◀"), b -> turn(-1)).dimensions(x, y, 22, 18).build());
		addDrawableChild(ButtonWidget.builder(Text.literal("▶"), b -> turn(1)).dimensions(x + 24, y, 22, 18).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("rapbattle.models.back"), b -> close())
			.dimensions(x + w - 100, y, 100, 18).build());

		if (all.isEmpty()) load(false);
	}

	private void load(boolean force) {
		loading = true;
		error = "";
		OpenRouterModels.fetch(force).thenAccept(list -> client.execute(() -> {
			if (gone) return;
			all = list;
			loading = false;
			page = 0;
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

	private String query() { return search == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT); }

	private void refilter() {
		String q = query();
		if (q.isEmpty()) {
			visible = all;
		} else {
			List<OpenRouterModels.Entry> out = new ArrayList<>();
			for (OpenRouterModels.Entry e : all) {
				if (e.id().toLowerCase(Locale.ROOT).contains(q) || e.name().toLowerCase(Locale.ROOT).contains(q)) out.add(e);
			}
			visible = out;
		}
	}

	private int pages() { return Math.max(1, (visible.size() + ROWS - 1) / ROWS); }

	private void turn(int by) {
		refilter();
		page = Math.max(0, Math.min(pages() - 1, page + by));
	}

	private void pick(int row) {
		refilter();
		int i = page * ROWS + row;
		if (i < 0 || i >= visible.size()) return;
		parent.setModel(visible.get(i).id());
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

	private Text label(OpenRouterModels.Entry e) {
		String price = e.free() ? Text.translatable("rapbattle.models.free").getString()
			: "$" + OpenRouterModels.price(e.promptPerM()) + " / $" + OpenRouterModels.price(e.completionPerM());
		String name = e.name();
		// The button clips its label, so keep the useful half: the model name, then the price.
		String text = textRenderer.trimToWidth(name, 190) + "  " + price + (e.schema() ? "  ✓" : "");
		return Text.literal(text);
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		sync();
		super.render(ctx, mouseX, mouseY, delta);
		ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, Ui.WHITE);
		int x = width / 2 - 150;

		if (loading) {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.models.loading"), width / 2, 200, Ui.YELLOW);
			return;
		}
		if (!error.isEmpty()) {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.models.list_failed", error), width / 2, 200, Ui.LOSS);
			return;
		}
		if (visible.isEmpty()) {
			ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("rapbattle.models.empty"), width / 2, 200, Ui.YELLOW);
			return;
		}
		String counter = (page + 1) + " / " + pages() + "   ·   " + Text.translatable("rapbattle.models.found", visible.size()).getString();
		ctx.drawTextWithShadow(textRenderer, Text.literal(counter), x + 54, 48 + ROWS * 20 + 7, 0xFF9AA0B8);
		boolean noKey = RapConfig.get().openRouterKey().isEmpty();
		ctx.drawCenteredTextWithShadow(textRenderer,
			Text.translatable(noKey ? "rapbattle.models.no_key" : "rapbattle.models.pick_hint"),
			width / 2, 48 + ROWS * 20 + 26, noKey ? Ui.LOSS : 0xFF9AA0B8);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (verticalAmount != 0) {
			turn(verticalAmount < 0 ? 1 : -1);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	/** The screen is gone: a late catalogue answer must not touch widgets that no longer exist. */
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
