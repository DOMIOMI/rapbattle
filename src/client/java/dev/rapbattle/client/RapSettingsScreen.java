package dev.rapbattle.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * Mod settings, split into categories instead of one wall of buttons: a rail on the left (звук / баттл / вид / сервис)
 * and a card on the right with that category's rows. The rows are drawn panels with switches and hand-drawn sliders, so
 * the screen looks like the battle HUD rather than a stack of vanilla buttons.
 * <p>
 * Everything is saved as soon as the screen closes; the beat volumes live here in "Звук" only, the old duplicate pair
 * on the main page is gone.
 */
public class RapSettingsScreen extends Screen {
	private static final String[] TABS = {"sound", "battle", "look", "service", "audit"};
	private static final int RAIL_W = 96, ROW = 22, GAP = 4;
	private static final int[] TAB_ICONS = {
		SettingsWidgets.Icons.SOUND, SettingsWidgets.Icons.BATTLE, SettingsWidgets.Icons.LOOK,
		SettingsWidgets.Icons.SERVICE, SettingsWidgets.Icons.AUDIT
	};
	private static final int AUDIT = 4;

	/** The journal page: where the list is drawn, how far it is scrolled and what the last button said. */
	private int logX, logY, logW, logH, logScroll;
	private Text logStatus;
	private static boolean auditOpenedThisSession;

	private final Screen parent;
	private int page;

	public RapSettingsScreen(Screen parent) {
		this(parent, 0);
	}

	public RapSettingsScreen(Screen parent, int page) {
		super(Text.translatable("rapbattle.settings.title"));
		this.parent = parent;
		this.page = Math.max(0, Math.min(TABS.length - 1, page));
	}

	@Override
	protected void init() {
		clearChildren();
		SettingsWidgets.Choice.closeOpened();
		logScroll = 0;
		ClientConfig c = ClientConfig.get();
		int railX = 8, top = 34;
		for (int i = 0; i < TABS.length; i++) {
			final int index = i;
			addDrawableChild(new SettingsWidgets.Tab(railX, top + i * ROW, RAIL_W,
				Text.translatable("rapbattle.settings.tab." + TABS[i]), TAB_ICONS[i],
				() -> page == index, () -> {
					page = index;
					clearAndInit();
				}));
		}

		int x = railX + RAIL_W + 10;
		int contentW = Math.max(120, width - x - 10);
		int gridTop = top + 30;
		int cols = contentW >= 340 ? 2 : 1;
		int colW = (contentW - (cols - 1) * GAP) / cols;

		List<ClickableWidget> rows = switch (page) {
			case 0 -> soundRows(c);
			case 1 -> battleRows(c);
			case 2 -> lookRows(c);
			case 3 -> serviceRows(c);
			default -> auditRows(c);
		};
		for (int i = 0; i < rows.size(); i++) {
			ClickableWidget row = rows.get(i);
			row.setX(x + (i % cols) * (colW + GAP));
			row.setY(gridTop + (i / cols) * ROW);
			row.setWidth(colW);
			addDrawableChild(row);
		}

		if (page == AUDIT) {
			int used = (rows.size() + cols - 1) / cols;
			logX = x;
			logY = gridTop + used * ROW + 4;
			logW = contentW;
			logH = Math.max(0, height - 54 - logY);
			dev.rapbattle.Audit.probeOutgoingIp();
			if (!auditOpenedThisSession) {
				auditOpenedThisSession = true;
				dev.rapbattle.RapConfig cfg = dev.rapbattle.RapConfig.get();
				dev.rapbattle.Audit.log(dev.rapbattle.Audit.SET, "настройки открыты · модель " + cfg.model()
					+ " · распознавание " + cfg.sttModelOrDefault() + " · микрофон "
					+ (c.micDevice == null || c.micDevice.isBlank() ? "системный" : c.micDevice));
			}
		} else {
			logH = 0;
		}

		addDrawableChild(new SettingsWidgets.Action(width - 10 - 96, height - 26, 96,
			Text.translatable("rapbattle.settings.done"), Ui.GREEN, this::close));
	}

	// ---------------------------------------------------------------- pages

	/** Music, crowd and everything about the microphone. */
	private List<ClickableWidget> soundRows(ClientConfig c) {
		List<ClickableWidget> rows = new ArrayList<>();
		rows.add(new SettingsWidgets.Slider(0, 0, 10, c.beatVolume,
			v -> c.beatVolume = v.floatValue(), v -> percent("rapbattle.settings.beat_volume", v)));
		rows.add(new SettingsWidgets.Slider(0, 0, 10, c.spectatorBeatVolume,
			v -> c.spectatorBeatVolume = v.floatValue(), v -> percent("rapbattle.settings.spectator_beat_volume", v)));
		rows.add(new SettingsWidgets.Slider(0, 0, 10, c.crowdVolume,
			v -> c.crowdVolume = v.floatValue(), v -> percent("rapbattle.sound.crowd", v)));
		rows.add(new SettingsWidgets.Toggle(0, 0, 10, Text.translatable("rapbattle.sound.mute_game_music"),
			() -> c.muteGameMusicInBattle, v -> c.muteGameMusicInBattle = v));
		rows.add(new SettingsWidgets.Choice<>(0, 0, 10, Text.translatable("rapbattle.sound.backend"),
			List.of(0, 1, 2), Math.max(0, Math.min(2, c.micBackend)),
			i -> Text.translatable("rapbattle.sound.backend." + i), v -> c.micBackend = v));
		List<String> microphones = withDevices(c.micDevice, AudioDevices.inputs());
		rows.add(new SettingsWidgets.Choice<>(0, 0, 10, Text.translatable("rapbattle.sound.mic"),
			microphones, c.micDevice == null ? "" : c.micDevice, RapSettingsScreen::deviceName, v -> c.micDevice = v));
		List<String> speakers = withDevices(c.speakerDevice, AudioDevices.outputs());
		rows.add(new SettingsWidgets.Choice<>(0, 0, 10, Text.translatable("rapbattle.sound.speakers"),
			speakers, c.speakerDevice == null ? "" : c.speakerDevice, RapSettingsScreen::deviceName, v -> c.speakerDevice = v));
		rows.add(new SettingsWidgets.Slider(0, 0, 10, (c.micGainDb + 10) / 20.0,
			v -> c.micGainDb = (int) Math.round(v * 20 - 10),
			v -> {
				int db = (int) Math.round(v * 20 - 10);
				return Text.translatable("rapbattle.sound.gain_value", (db > 0 ? "+" : "") + db);
			}));
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.sound.check_mic"), Ui.GREEN, () -> {
			ClientConfig.save();
			client.setScreen(new MicTestScreen(this));
		}));
		return rows;
	}

	/** The beat, the camera, the dance and the latency calibration. */
	private List<ClickableWidget> battleRows(ClientConfig c) {
		List<ClickableWidget> rows = new ArrayList<>();
		rows.add(new SettingsWidgets.Toggle(0, 0, 10, Text.translatable("rapbattle.settings.real_beats"),
			() -> c.realBeats, v -> c.realBeats = v));
		rows.add(new SettingsWidgets.Toggle(0, 0, 10, Text.translatable("rapbattle.settings.intro"),
			() -> c.intro, v -> c.intro = v));
		rows.add(new SettingsWidgets.Toggle(0, 0, 10, Text.translatable("rapbattle.settings.camera_motion"),
			() -> c.cameraMotion, v -> c.cameraMotion = v));
		rows.add(new SettingsWidgets.Choice<>(0, 0, 10, Text.translatable("rapbattle.settings.victory_dance"),
			List.of(0, 1, 2, 3), Math.floorMod(c.victoryDance, 4),
			i -> Text.translatable("rapbattle.settings.dance." + i), v -> c.victoryDance = v));
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.settings.latency", c.latencyMs), Ui.CYAN,
			() -> client.setScreen(new CalibrationScreen(this))));
		SettingsWidgets.Action guide = new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.settings.guide"), Ui.GOLD, () -> {
			if (client.getNetworkHandler() != null) {
				net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
					new dev.rapbattle.net.Payloads.ActionC2S("{\"type\":\"guide\"}"));
				client.setScreen(null);
			}
		});
		guide.active = client.getNetworkHandler() != null;
		rows.add(guide);
		return rows;
	}

	/** Animations, props, effects and the MC's handwriting. */
	private List<ClickableWidget> lookRows(ClientConfig c) {
		List<ClickableWidget> rows = new ArrayList<>();
		rows.add(new SettingsWidgets.Toggle(0, 0, 10, Text.translatable("rapbattle.settings.animations"),
			() -> c.animations, v -> c.animations = v));
		rows.add(new SettingsWidgets.Toggle(0, 0, 10, Text.translatable("rapbattle.settings.bling"),
			() -> c.bling, v -> c.bling = v));
		rows.add(new SettingsWidgets.Toggle(0, 0, 10, Text.translatable("rapbattle.settings.stage_fx"),
			() -> c.stageFx, v -> c.stageFx = v));
		rows.add(new SettingsWidgets.Toggle(0, 0, 10, Text.translatable("rapbattle.settings.spectator_hud"),
			() -> c.spectatorHud, v -> c.spectatorHud = v));
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.settings.style"), Ui.BOSS,
			() -> client.setScreen(new StyleScreen(this))));
		return rows;
	}

	/** Keys, models and the calibration, plus what this screen actually changes. */
	private List<ClickableWidget> serviceRows(ClientConfig c) {
		List<ClickableWidget> rows = new ArrayList<>();
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.settings.api_keys"), Ui.CYAN,
			() -> client.setScreen(new KeysScreen(this))));
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.settings.latency", c.latencyMs), Ui.GOLD,
			() -> client.setScreen(new CalibrationScreen(this))));
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.settings.style"), Ui.BOSS,
			() -> client.setScreen(new StyleScreen(this))));
		return rows;
	}

	/** The journal: what was asked, what came back, how long it took, from where. */
	private List<ClickableWidget> auditRows(ClientConfig c) {
		List<ClickableWidget> rows = new ArrayList<>();
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.audit.refresh"), Ui.CYAN,
			this::clearAndInit));
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.audit.save"), Ui.GREEN, () -> {
			try {
				java.nio.file.Path out = dev.rapbattle.Audit.saveCopy();
				logStatus = Text.translatable("rapbattle.audit.saved", out.toString());
				dev.rapbattle.Audit.log(dev.rapbattle.Audit.SET, "журнал сохранён в " + out);
			} catch (Exception e) {
				logStatus = Text.translatable("rapbattle.audit.save_failed", String.valueOf(e.getMessage()));
			}
		}));
		rows.add(new SettingsWidgets.Action(0, 0, 10, Text.translatable("rapbattle.audit.clear"), Ui.BOSS, () -> {
			dev.rapbattle.Audit.clear();
			logStatus = null;
			clearAndInit();
		}));
		return rows;
	}

	// ---------------------------------------------------------------- helpers

	private static Text percent(String key, double value) {
		return Text.translatable("rapbattle.sound.percent", Text.translatable(key), Math.round(value * 100));
	}

	/** Every device, with "system default" first; a device that has gone away stays in the list instead of vanishing. */
	private static List<String> withDevices(String current, List<String> found) {
		List<String> list = new ArrayList<>();
		list.add("");
		list.addAll(found);
		if (current != null && !current.isBlank() && !list.contains(current)) list.add(current);
		return list;
	}

	private static Text deviceName(String name) {
		if (name == null || name.isEmpty()) return Text.translatable("rapbattle.sound.default_device");
		return Text.literal(name);
	}

	// ---------------------------------------------------------------- drawing

	@Override
	public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
		super.renderBackground(ctx, mouseX, mouseY, delta);
		int railX = 8, top = 34;
		// Rail: one dark plate behind the four categories.
		Ui.panel(ctx, railX - 4, top - 4, RAIL_W + 8, TABS.length * ROW + 6, Ui.GOLD, 0.85f);
		// Card for the open page.
		int x = railX + RAIL_W + 10;
		int contentW = Math.max(120, width - x - 10);
		Ui.panel(ctx, x - 6, top - 4, contentW + 12, height - top - 26, Ui.GOLD, 0.85f);
		ctx.drawTextWithShadow(textRenderer, Text.translatable("rapbattle.settings.page." + TABS[page]).copy().formatted(net.minecraft.util.Formatting.BOLD),
			x, top + 2, Ui.WHITE);
		ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(
			Text.translatable("rapbattle.settings.page." + TABS[page] + ".hint").getString(), contentW), x, top + 14, Ui.DIM);
		// A slanted title tab in the corner, the same shape the HUD uses.
		Ui.tab(ctx, textRenderer, title.getString(), railX, 30, Ui.GOLD, Ui.WHITE);
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		super.render(ctx, mouseX, mouseY, delta);
		if (page == AUDIT) renderAudit(ctx);
		String hint = Text.translatable("rapbattle.settings.saved_hint").getString();
		ctx.drawTextWithShadow(textRenderer, Text.literal(hint), 10, height - 20, Ui.DIM);
		// The unfolded list of a choice is drawn last, over the rows it belongs to.
		SettingsWidgets.Choice<?> unfolded = SettingsWidgets.Choice.opened();
		if (unfolded != null) unfolded.renderPopup(ctx, mouseX, mouseY, height);
	}

	/** The journal itself: newest first, one line each, with the file it is written to. */
	private void renderAudit(DrawContext ctx) {
		if (logH < 24) return;
		List<dev.rapbattle.Audit.Entry> all = dev.rapbattle.Audit.entries();
		String where = dev.rapbattle.Audit.file().toString();
		ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(
			Text.translatable("rapbattle.audit.count", all.size()).getString(), logW / 2), logX, logY, Ui.DIM);
		ctx.drawTextWithShadow(textRenderer, Text.literal(textRenderer.trimToWidth(where, logW / 2)),
			logX + logW - textRenderer.getWidth(textRenderer.trimToWidth(where, logW / 2)), logY, 0xFF5A6078);
		if (logStatus != null) {
			ctx.drawTextWithShadow(textRenderer, Text.literal(textRenderer.trimToWidth(logStatus.getString(), logW)),
				logX, logY + 10, Ui.GREEN);
		}
		int top = logY + 22;
		int lines = Math.max(0, (logH - 24) / 10);
		if (all.isEmpty()) {
			ctx.drawTextWithShadow(textRenderer, Text.translatable("rapbattle.audit.empty"), logX, top, Ui.DIM);
			return;
		}
		logScroll = Math.max(0, Math.min(logScroll, Math.max(0, all.size() - lines)));
		for (int i = 0; i < lines; i++) {
			int index = all.size() - 1 - logScroll - i;
			if (index < 0) break;
			dev.rapbattle.Audit.Entry e = all.get(index);
			int y = top + i * 10;
			if ((i & 1) == 0) ctx.fill(logX - 2, y - 1, logX + logW, y + 9, 0x18FFFFFF);
			ctx.drawTextWithShadow(textRenderer, Text.literal(dev.rapbattle.Audit.time(e.at())), logX, y, 0xFF736E88);
			ctx.drawTextWithShadow(textRenderer, Text.literal(e.kind()), logX + 46, y, kindColour(e.kind()));
			String text = textRenderer.trimToWidth(e.text(), logW - 80);
			ctx.drawTextWithShadow(textRenderer, Text.literal(text), logX + 76, y, Ui.TEXT);
		}
	}

	private static int kindColour(String kind) {
		return switch (kind) {
			case dev.rapbattle.Audit.STT -> 0xFF5BD1E6;
			case dev.rapbattle.Audit.AI -> Ui.GOLD;
			case dev.rapbattle.Audit.PING -> Ui.GREEN;
			case dev.rapbattle.Audit.NET -> 0xFFB48CFF;
			case dev.rapbattle.Audit.MIC -> Ui.DIM;
			default -> Ui.WHITE;
		};
	}

	@Override
	public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
		SettingsWidgets.Choice<?> unfolded = SettingsWidgets.Choice.opened();
		if (unfolded != null) {
			if (unfolded.clickPopup(click.x(), click.y())) return true;
			// A click on the row itself folds the list by itself; anywhere else folds it and does its own job.
			if (unfolded.isMouseOver(click.x(), click.y())) return super.mouseClicked(click, doubled);
			SettingsWidgets.Choice.closeOpened();
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		SettingsWidgets.Choice<?> unfolded = SettingsWidgets.Choice.opened();
		if (unfolded != null && unfolded.scrollPopup(vertical)) return true;
		if (page == AUDIT && vertical != 0) {
			logScroll = (int) Math.max(0, logScroll - Math.signum(vertical) * 3);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
		if (SettingsWidgets.Choice.opened() != null && (input.key() == 256 || input.key() == 257)) {
			SettingsWidgets.Choice.closeOpened();
			return true;
		}
		return super.keyPressed(input);
	}

	@Override
	public void close() {
		SettingsWidgets.Choice.closeOpened();
		ClientConfig.save();
		client.setScreen(parent);
	}
}
