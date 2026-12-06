package com.warofthegods.replay;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

/**
 * What a player or commander holds and wears, as a replay records it: five slots, the held item then boots, leggings,
 * chestplate and helmet, each null or {"item", "damage", "color"}, color only for dyed leather.
 */
public final class Gear {

    public static final int SLOTS = 5;

    private Gear() {}

    /** The gear the entity holds and wears now. */
    public static JsonArray of(EntityLivingBase entity) {
        JsonArray gear = new JsonArray();
        for (int slot = 0; slot < SLOTS; slot++) {
            gear.add(stackJson(entity.getEquipmentInSlot(slot)));
        }
        return gear;
    }

    private static JsonElement stackJson(ItemStack stack) {
        if (stack == null || stack.getItem() == null) {
            return JsonNull.INSTANCE;
        }
        Object name = Item.itemRegistry.getNameForObject(stack.getItem());
        if (name == null) {
            return JsonNull.INSTANCE;
        }
        JsonObject json = new JsonObject();
        json.addProperty("item", name.toString());
        if (stack.getItemDamage() != 0) {
            json.addProperty("damage", stack.getItemDamage());
        }
        if (stack.getItem() instanceof ItemArmor && ((ItemArmor) stack.getItem()).hasColor(stack)) {
            json.addProperty("color", ((ItemArmor) stack.getItem()).getColor(stack));
        }
        return json;
    }

    /** Puts recorded gear on an entity; slots naming items this game does not have are left empty. */
    public static void put(EntityLivingBase entity, JsonArray gear) {
        for (int slot = 0; slot < SLOTS; slot++) {
            JsonElement element = slot < gear.size() ? gear.get(slot) : JsonNull.INSTANCE;
            entity.setCurrentItemOrArmor(slot, stack(element));
        }
    }

    static ItemStack stack(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        JsonObject json = element.getAsJsonObject();
        if (!json.has("item")) {
            return null;
        }
        Object found = Item.itemRegistry.getObject(
            json.get("item")
                .getAsString());
        if (!(found instanceof Item)) {
            return null;
        }
        Item item = (Item) found;
        ItemStack stack = new ItemStack(
            item,
            1,
            json.has("damage") ? json.get("damage")
                .getAsInt() : 0);
        if (json.has("color") && item instanceof ItemArmor) {
            ((ItemArmor) item).func_82813_b(
                stack,
                json.get("color")
                    .getAsInt());
        }
        return stack;
    }
}
