package dev.rapbattle.battle;

import dev.rapbattle.Lang;
import dev.rapbattle.RapBattle;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.ItemGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * The mod's own creative tab: every microphone (the homemade one and all the trophies) and the handbook.
 * <p>
 * A microphone here is a lightning rod (or an end rod, for bosses) with custom data, so in the vanilla creative tabs it
 * would sit among the rods as an ordinary stick of copper and could not be taken as "a microphone" at all. Without this
 * tab the only way to get one was to craft it or to beat a legend.
 */
public final class CreativeTab {
	private CreativeTab() {}

	public static final String NAME = "rapbattle.tab";
	public static final RegistryKey<ItemGroup> KEY =
		RegistryKey.of(RegistryKeys.ITEM_GROUP, Identifier.of(RapBattle.MOD_ID, "main"));

	/** The vanilla "Tools & Utilities" tab, found by id so no private field has to be reached for. */
	private static final RegistryKey<ItemGroup> TOOLS =
		RegistryKey.of(RegistryKeys.ITEM_GROUP, Identifier.ofVanilla("tools_and_utilities"));

	public static void register() {
		ItemGroup group = FabricItemGroup.builder()
			.displayName(Text.translatable(NAME))
			.icon(() -> Trophies.stack(Trophies.TrophyPerk.DEFAULT))
			.entries((context, entries) -> {
				for (Trophies.TrophyPerk perk : Trophies.TrophyPerk.values()) entries.add(Trophies.stack(perk));
				entries.add(GuideBook.create(Lang.RU));
			})
			.build();
		Registry.register(Registries.ITEM_GROUP, KEY, group);
		// Also into the vanilla tools tab: that is where players look for a microphone, and a tab of our own may sit on
		// the second page of the creative inventory.
		ItemGroupEvents.modifyEntriesEvent(TOOLS).register(entries -> {
			for (Trophies.TrophyPerk perk : Trophies.TrophyPerk.values()) entries.add(Trophies.stack(perk));
			entries.add(GuideBook.create(Lang.RU));
		});
	}
}
