/*
 * This file is part of HuskSync, licensed under the Apache License 2.0.
 *
 *  Copyright (c) William278 <will27528@gmail.com>
 *  Copyright (c) contributors
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package net.william278.husksync.data;

import com.google.gson.reflect.TypeToken;
import de.tr7zw.changeme.nbtapi.NBT;
import de.tr7zw.changeme.nbtapi.NBTCompound;
import de.tr7zw.changeme.nbtapi.NBTContainer;
import de.tr7zw.changeme.nbtapi.iface.ReadWriteNBT;
import de.tr7zw.changeme.nbtapi.iface.ReadWriteNBTCompoundList;
import de.tr7zw.changeme.nbtapi.utils.DataFixerUtil;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import net.william278.desertwell.util.Version;
import net.william278.husksync.BukkitHuskSync;
import net.william278.husksync.HuskSync;
import net.william278.husksync.adapter.Adaptable;
import net.william278.husksync.api.HuskSyncAPI;
import net.william278.husksync.util.DataVersionSupplier;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.logging.Level;

import static net.william278.husksync.data.BukkitData.Items.Inventory.INVENTORY_SLOT_COUNT;
import static net.william278.husksync.data.Data.Items.Inventory.HELD_ITEM_SLOT_TAG;
import static net.william278.husksync.data.Data.Items.Inventory.ITEMS_TAG;

@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BukkitSerializer {

    protected final HuskSync plugin;

    @SuppressWarnings("unused")
    public BukkitSerializer(@NotNull HuskSyncAPI api) {
        this.plugin = api.getPlugin();
    }

    @ApiStatus.Internal
    @NotNull
    public HuskSync getPlugin() {
        return plugin;
    }

    public static class Inventory extends BukkitSerializer implements Serializer<BukkitData.Items.Inventory>,
            ItemDeserializer {

        public Inventory(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public BukkitData.Items.Inventory deserialize(@NotNull String serialized, @NotNull Version dataMcVersion)
                throws DeserializationException {
            final ReadWriteNBT root = NBT.parseNBT(serialized);
            final ReadWriteNBT items = root.hasTag(ITEMS_TAG) ? root.getCompound(ITEMS_TAG) : null;
            return BukkitData.Items.Inventory.from(
                    items != null ? getItems(items, dataMcVersion) : new ItemStack[INVENTORY_SLOT_COUNT],
                    root.hasTag(HELD_ITEM_SLOT_TAG) ? root.getInteger(HELD_ITEM_SLOT_TAG) : 0
            );
        }

        @Override
        public BukkitData.Items.Inventory deserialize(@NotNull String serialized) {
            return deserialize(serialized, plugin.getMinecraftVersion());
        }

        @NotNull
        @Override
        public String serialize(@NotNull BukkitData.Items.Inventory data) throws SerializationException {
            final ReadWriteNBT root = NBT.createNBTObject();
            root.setItemStackArray(ITEMS_TAG, data.getContents());
            root.setInteger(HELD_ITEM_SLOT_TAG, data.getHeldItemSlot());
            return root.toString();
        }

    }

    public static class EnderChest extends BukkitSerializer implements Serializer<BukkitData.Items.EnderChest>,
            ItemDeserializer {

        public EnderChest(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public BukkitData.Items.EnderChest deserialize(@NotNull String serialized, @NotNull Version dataMcVersion)
                throws DeserializationException {

            final ItemStack[] items = getItems(NBT.parseNBT(serialized), dataMcVersion);
            return items == null ? BukkitData.Items.EnderChest.empty() : BukkitData.Items.EnderChest.adapt(items);
        }

        @Override
        public BukkitData.Items.EnderChest deserialize(@NotNull String serialized) {
            return deserialize(serialized, plugin.getMinecraftVersion());
        }

        @NotNull
        @Override
        public String serialize(@NotNull BukkitData.Items.EnderChest data) throws SerializationException {
            return NBT.itemStackArrayToNBT(data.getContents()).toString();
        }
    }

    // Utility interface for deserializing and upgrading item stacks from legacy versions
    private interface ItemDeserializer {

        @Nullable
        default ItemStack[] getItems(@NotNull ReadWriteNBT tag, @NotNull Version mcVersion) {
            if (mcVersion.compareTo(getPlugin().getMinecraftVersion()) < 0) {
                return upgradeItemStacks((NBTCompound) tag, mcVersion);
            }
            return NBT.itemStackArrayFromNBT(tag);
        }

        @NotNull
        private ItemStack @NotNull [] upgradeItemStacks(@NotNull NBTCompound itemsNbt, @NotNull Version mcVersion) {
            final ReadWriteNBTCompoundList items = itemsNbt.getCompoundList("items");
            final ItemStack[] itemStacks = new ItemStack[itemsNbt.getInteger("size")];
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i) == null) {
                    itemStacks[i] = new ItemStack(Material.AIR);
                    continue;
                }
                try {
                    ReadWriteNBT itemNBT = upgradeItemData(items.get(i), mcVersion);
                    if (mcVersion.toStringWithoutMetadata().equals("1.21.1") && getPlugin().getMinecraftVersion().toStringWithoutMetadata().equals("1.21.8")) {
                        getPlugin().log(Level.INFO, "Detected old datas, fixing enchants...");
                        processItem(itemNBT);

                    }
                    itemStacks[i] = NBT.itemStackFromNBT(itemNBT);
                } catch (Throwable e) {
                    // TODO DO CONVERSION TwT
                    e.printStackTrace();
                    itemStacks[i] = new ItemStack(Material.AIR);
                }
            }
            return itemStacks;
        }

        private void processItem(ReadWriteNBT item) {
            ReadWriteNBT components = item.getCompound("components");

            if (components != null) {


                // Shulker box
                ReadWriteNBTCompoundList container = components.getCompoundList("minecraft:container");
                if (container != null) {
                    for (ReadWriteNBT items : container) {
                        ReadWriteNBT itemInContainer = items.getCompound("item");
                        if (itemInContainer != null)
                            processItem(itemInContainer);
                    }
                }


                // bundle
                ReadWriteNBTCompoundList bundle = components.getCompoundList("minecraft:bundle_contents");
                if (bundle != null) {
                    for (ReadWriteNBT itemInBundle : bundle) {
                        processItem(itemInBundle);
                    }
                }

                // Enchanted books
                ReadWriteNBT enchantsBook = components.resolveCompound("minecraft:stored_enchantments");
                if (enchantsBook != null) {
                    for (String key : enchantsBook.getKeys()) {
                        String newKey = getExcellentEnchantReplacement(key);
                        if (newKey == null) {
                            enchantsBook.removeKey(key);
                        } else if (!newKey.equals(key)) {
                            int value = enchantsBook.getInteger(key);
                            enchantsBook.removeKey(key);
                            enchantsBook.setInteger(newKey, value);
                        }
                    }
                } else {
                    getPlugin().log(Level.INFO, "enchants component not found !");
                }

                ReadWriteNBT enchants = components.resolveCompound("minecraft:enchantments");
                if (enchants != null) {
                    for (String key : enchants.getKeys()) {
                        String newKey = getExcellentEnchantReplacement(key);
                        if (newKey == null) {
                            enchants.removeKey(key);
                        } else if (!newKey.equals(key)) {
                            int value = enchants.getInteger(key);
                            enchants.removeKey(key);
                            enchants.setInteger(newKey, value);
                        }
                    }
                } else {
                    getPlugin().log(Level.INFO, "enchants component not found !");
                }
            } else {
                getPlugin().log(Level.INFO, "components not found !");
            }

        }





        private String getExcellentEnchantReplacement(String key) {
            return switch (key) {
                case "minecraft:aquaman" -> "excellentenchants:water_breathing";
                case "minecraft:soulbound" -> "excellentenchants:soulbound";
                case "minecraft:night_vision" -> "excellentenchants:night_vision";
                case "minecraft:bane_of_netherspawn" -> "excellentenchants:bane_of_netherspawn";
                case "minecraft:bunny_hop" -> "excellentenchants:jumping";
                case "minecraft:cold_steel" -> "excellentenchants:cold_steel";
                case "minecraft:confusing_arrows" -> "excellentenchants:confusing_arrows";
                case "minecraft:confusion" -> "excellentenchants:confusion";
                case "minecraft:curse_of_breaking" -> "excellentenchants:curse_of_breaking";
                case "minecraft:curse_of_death" -> "excellentenchants:curse_of_death";
                case "minecraft:curse_of_drowned" -> "excellentenchants:curse_of_drowned";
                case "minecraft:curse_of_fragility" -> "excellentenchants:curse_of_fragility";
                case "minecraft:curse_of_mediocrity" -> "excellentenchants:curse_of_mediocrity";
                case "minecraft:curse_of_misfortune" -> "excellentenchants:curse_of_misfortune";
                case "minecraft:darkness_arrows" -> "excellentenchants:darkness_arrows";
                case "minecraft:darkness_cloak" -> "excellentenchants:darkness_cloak";
                case "minecraft:decapitator" -> "excellentenchants:decapitator";
                case "minecraft:dragonfire_arrows" -> "excellentenchants:dragonfire_arrows";
                case "minecraft:electrified_arrows" -> "excellentenchants:electrified_arrows";
                case "minecraft:elemental_protection" -> "excellentenchants:elemental_protection";
                case "minecraft:ender_bow" -> "excellentenchants:ender_bow";
                case "minecraft:exhaust" -> "excellentenchants:exhaust";
                case "minecraft:explosive_arrows" -> "excellentenchants:explosive_arrows";
                case "minecraft:fire_shield" -> "excellentenchants:fire_shield";
                case "minecraft:flame_walker" -> "excellentenchants:flame_walker";
                case "minecraft:flare" -> "excellentenchants:flare";
                case "minecraft:ghast" -> "excellentenchants:ghast";
                case "minecraft:hardened" -> "excellentenchants:hardened";
                case "minecraft:haste" -> "excellentenchants:haste";
                case "minecraft:hover" -> "excellentenchants:hover";
                case "minecraft:ice_aspect" -> "excellentenchants:ice_aspect";
                case "minecraft:ice_shield" -> "excellentenchants:ice_shield";
                case "minecraft:nimble" -> "excellentenchants:nimble";
                case "minecraft:paralyze" -> "excellentenchants:paralyze";
                case "minecraft:poisoned_arrows" -> "excellentenchants:poisoned_arrows";
                case "minecraft:rage" -> "excellentenchants:rage";
                case "minecraft:rebound" -> "excellentenchants:rebound";
                case "minecraft:replanter" -> "excellentenchants:replanter";
                case "minecraft:restore" -> "excellentenchants:restore";
                case "minecraft:river_master" -> "excellentenchants:river_master";
                case "minecraft:rocket" -> "excellentenchants:rocket";
                case "minecraft:saturation" -> "excellentenchants:saturation";
                case "minecraft:seasoned_angler" -> "excellentenchants:seasoned_angler";
                case "minecraft:self_destruction" -> "excellentenchants:kamikadze";
                case "minecraft:smelter" -> "excellentenchants:smelter";
                case "minecraft:sniper" -> "excellentenchants:sniper";
                case "minecraft:stopping_force" -> "excellentenchants:stopping_force";
                case "minecraft:surprise" -> null;
                case "minecraft:telekinesis" -> "excellentenchants:telekinesis";
                case "minecraft:thunder" -> "excellentenchants:thunder";
                case "minecraft:tunnel" -> "excellentenchants:tunnel";
                case "minecraft:vampire" -> "excellentenchants:vampire";
                case "minecraft:vampiric_arrows" -> "excellentenchants:vampiric_arrows";
                case "minecraft:venom" -> "excellentenchants:venom";
                case "minecraft:wither" -> "excellentenchants:wither";
                case "minecraft:withered_arrows" -> "excellentenchants:withered_arrows";
                default -> key;
            };
        }

        @NotNull
        private ReadWriteNBT upgradeItemData(@NotNull ReadWriteNBT tag, @NotNull Version mcVersion)
                throws NoSuchFieldException, IllegalAccessException {
            return DataFixerUtil.fixUpItemData(
                    tag,
                    getPlugin().getDataVersion(mcVersion),
                    DataFixerUtil.getCurrentVersion()
            );
        }

        @NotNull
        HuskSync getPlugin();
    }

    public static class PotionEffects extends BukkitSerializer implements Serializer<BukkitData.PotionEffects> {

        private static final TypeToken<List<Data.PotionEffects.Effect>> TYPE = new TypeToken<>() {
        };

        public PotionEffects(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public BukkitData.PotionEffects deserialize(@NotNull String serialized) throws DeserializationException {
            return BukkitData.PotionEffects.adapt(
                    plugin.getGson().fromJson(serialized, TYPE.getType())
            );
        }

        @NotNull
        @Override
        public String serialize(@NotNull BukkitData.PotionEffects element) throws SerializationException {
            return plugin.getGson().toJson(element.getActiveEffects());
        }

    }

    public static class Advancements extends BukkitSerializer implements Serializer<BukkitData.Advancements> {

        private static final TypeToken<List<Data.Advancements.Advancement>> TYPE = new TypeToken<>() {
        };

        public Advancements(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public BukkitData.Advancements deserialize(@NotNull String serialized) throws DeserializationException {
            return BukkitData.Advancements.from(
                    plugin.getGson().fromJson(serialized, TYPE.getType())
            );
        }

        @NotNull
        @Override
        public String serialize(@NotNull BukkitData.Advancements element) throws SerializationException {
            return plugin.getGson().toJson(element.getCompleted());
        }
    }

    public static class PersistentData extends BukkitSerializer implements Serializer<BukkitData.PersistentData> {

        public PersistentData(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public BukkitData.PersistentData deserialize(@NotNull String serialized) throws DeserializationException {
            return BukkitData.PersistentData.from((NBTContainer) NBT.parseNBT(serialized));
        }

        @NotNull
        @Override
        public String serialize(@NotNull BukkitData.PersistentData element) throws SerializationException {
            return element.getPersistentData().toString();
        }

    }

    /**
     * @deprecated Use {@link Serializer.Json} in the common module instead
     */
    @Deprecated(since = "2.6")
    public class Json<T extends Data & Adaptable> extends Serializer.Json<T> {

        public Json(@NotNull HuskSync plugin, @NotNull Class<T> type) {
            super(plugin, type);
        }

        @NotNull
        public BukkitHuskSync getPlugin() {
            return (BukkitHuskSync) plugin;
        }

    }

}
