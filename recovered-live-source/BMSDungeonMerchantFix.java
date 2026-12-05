/*
 * Decompiled with CFR 0.152.
 */
import io.lumine.mythic.api.adapters.AbstractItemStack;
import io.lumine.mythic.bukkit.BukkitAdapter;
import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.items.MythicItem;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.TradeSelectEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class BMSDungeonMerchantFix
extends JavaPlugin
implements Listener {
    private final Map<UUID, Choice> choices = new HashMap<UUID, Choice>();
    private int repairs;
    private int blocked;

    public void onEnable() {
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)this);
        this.getLogger().info("HellDungeon merchant selection sync and purchase guard enabled.");
    }

    private boolean applicable(Merchant merchant) {
        if (!(merchant instanceof Entity)) {
            return false;
        }
        Entity entity = (Entity)merchant;
        return MythicBukkit.inst().getMobManager().getActiveMob(entity.getUniqueId()).map(activeMob -> activeMob.getType().getInternalName().equals("merchant2")).orElse(false);
    }

    private Choice choice(Player player, MerchantInventory merchantInventory) {
        Choice choice = this.choices.get(player.getUniqueId());
        return choice != null && choice.merchant.equals((Object)merchantInventory.getMerchant()) ? choice : null;
    }

    private boolean valid(Choice choice) {
        return choice != null && choice.index >= 0 && choice.index < choice.merchant.getRecipeCount();
    }

    private boolean same(ItemStack itemStack, ItemStack itemStack2) {
        return itemStack != null && itemStack2 != null && itemStack.getAmount() == itemStack2.getAmount() && itemStack.isSimilar(itemStack2);
    }

    private boolean sameRecipe(MerchantRecipe merchantRecipe, MerchantRecipe merchantRecipe2) {
        if (!this.same(merchantRecipe.getResult(), merchantRecipe2.getResult())) {
            return false;
        }
        List list = merchantRecipe.getIngredients();
        List list2 = merchantRecipe2.getIngredients();
        if (list.size() != list2.size()) {
            return false;
        }
        for (int i = 0; i < list.size(); ++i) {
            if (this.same((ItemStack)list.get(i), (ItemStack)list2.get(i))) continue;
            return false;
        }
        return true;
    }

    private void sync(Player player, MerchantInventory merchantInventory, Choice choice) {
        if (!this.valid(choice) || player.getOpenInventory().getTopInventory() != merchantInventory) {
            return;
        }
        try {
            Object object = merchantInventory.getClass().getMethod("getInventory", new Class[0]).invoke((Object)merchantInventory, new Object[0]);
            object.getClass().getMethod("setSelectionHint", Integer.TYPE).invoke(object, choice.index);
        }
        catch (ReflectiveOperationException reflectiveOperationException) {
            throw new IllegalStateException("26.2 merchant selection API unavailable", reflectiveOperationException);
        }
    }

    private void refresh(Player player, MerchantInventory merchantInventory, Choice choice) {
        Bukkit.getScheduler().runTask((Plugin)this, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory() == merchantInventory) {
                this.sync(player, merchantInventory, choice);
                player.updateInventory();
            }
        });
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void selected(TradeSelectEvent tradeSelectEvent) {
        Player player;
        Object object;
        block5: {
            block4: {
                object = tradeSelectEvent.getWhoClicked();
                if (!(object instanceof Player)) break block4;
                player = (Player)object;
                if (this.applicable(tradeSelectEvent.getMerchant())) break block5;
            }
            return;
        }
        object = new Choice(tradeSelectEvent.getMerchant(), tradeSelectEvent.getIndex());
        if (!this.valid((Choice)object)) {
            return;
        }
        this.choices.put(player.getUniqueId(), (Choice)object);
        this.refresh(player, tradeSelectEvent.getInventory(), (Choice)object);
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void click(InventoryClickEvent inventoryClickEvent) {
        MerchantInventory merchantInventory;
        Player player;
        Object object;
        block7: {
            block6: {
                if (inventoryClickEvent.getRawSlot() != 2 || !((object = inventoryClickEvent.getWhoClicked()) instanceof Player)) break block6;
                player = (Player)object;
                object = inventoryClickEvent.getView().getTopInventory();
                if (object instanceof MerchantInventory && this.applicable((merchantInventory = (MerchantInventory)object).getMerchant())) break block7;
            }
            return;
        }
        object = this.choice(player, merchantInventory);
        if (!this.valid((Choice)object)) {
            inventoryClickEvent.setCancelled(true);
            player.updateInventory();
            return;
        }
        ItemStack itemStack = inventoryClickEvent.getCurrentItem();
        inventoryClickEvent.setCancelled(true);
        this.sync(player, merchantInventory, (Choice)object);
        MerchantRecipe merchantRecipe = object.merchant.getRecipe(object.index);
        if (!this.same(itemStack, merchantRecipe.getResult()) || !this.same(merchantInventory.getItem(2), merchantRecipe.getResult())) {
            ++this.repairs;
            this.refresh(player, merchantInventory, (Choice)object);
        } else {
            inventoryClickEvent.setCancelled(false);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void purchase(PlayerPurchaseEvent playerPurchaseEvent) {
        if (!this.applicable(playerPurchaseEvent.getMerchant())) {
            return;
        }
        Player player = playerPurchaseEvent.getPlayer();
        Choice choice = this.choices.get(player.getUniqueId());
        if (!(this.valid(choice) && choice.merchant.equals((Object)playerPurchaseEvent.getMerchant()) && this.sameRecipe(playerPurchaseEvent.getTrade(), choice.merchant.getRecipe(choice.index)))) {
            playerPurchaseEvent.setCancelled(true);
            ++this.blocked;
            Inventory inventory = player.getOpenInventory().getTopInventory();
            if (inventory instanceof MerchantInventory) {
                MerchantInventory merchantInventory = (MerchantInventory)inventory;
                if (this.valid(choice)) {
                    this.refresh(player, merchantInventory, choice);
                }
            }
            this.getLogger().warning("Blocked mismatched HellDungeon purchase before payment; selected row=" + String.valueOf(choice == null ? "unknown" : Integer.valueOf(choice.index)));
        }
    }

    @EventHandler
    public void opened(InventoryOpenEvent inventoryOpenEvent) {
        HumanEntity humanEntity = inventoryOpenEvent.getPlayer();
        if (humanEntity instanceof Player) {
            MerchantInventory merchantInventory;
            Player player = (Player)humanEntity;
            humanEntity = inventoryOpenEvent.getInventory();
            if (humanEntity instanceof MerchantInventory && this.applicable((merchantInventory = (MerchantInventory)humanEntity).getMerchant())) {
                this.choices.put(player.getUniqueId(), new Choice(merchantInventory.getMerchant(), 0));
            }
        }
    }

    @EventHandler
    public void closed(InventoryCloseEvent inventoryCloseEvent) {
        this.choices.remove(inventoryCloseEvent.getPlayer().getUniqueId());
    }

    @EventHandler
    public void quit(PlayerQuitEvent playerQuitEvent) {
        this.choices.remove(playerQuitEvent.getPlayer().getUniqueId());
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string2, String[] stringArray) {
        if (stringArray.length > 0 && stringArray[0].equalsIgnoreCase("inspect")) {
            for (String string3 : List.of("ForgemasterHammer", "DemonicChestplate", "NecromancerHelmet", "KnightBoots")) {
                MythicItem mythicItem = (MythicItem)MythicBukkit.inst().getItemManager().getItem(string3).orElseThrow();
                ItemStack itemStack = BukkitAdapter.adapt((AbstractItemStack)mythicItem.generateItemStack(1));
                ItemMeta itemMeta = itemStack.getItemMeta();
                List list = itemMeta.hasLore() ? itemMeta.getLore() : List.of();
                commandSender.sendMessage("ITEMCHECK " + string3 + " unresolved=" + list.stream().filter(string -> string.contains("<stat.") || string.contains("<item.stat.")).count() + " equipment=" + String.valueOf(itemMeta.hasEquippable() ? itemMeta.getEquippable().getModel() : "none"));
                for (String string4 : list) {
                    if (!string4.contains("Attack Damage") && !string4.contains("<item.stat.") && !string4.contains("Regeneration") && !string4.contains("Critical") && !string4.contains("Bonus Damage")) continue;
                    commandSender.sendMessage(string4);
                }
            }
            return true;
        }
        commandSender.sendMessage("BMSDungeonMerchantFix | scoped to merchant2 | selection repairs=" + this.repairs + " | blocked mismatches=" + this.blocked);
        return true;
    }

    private record Choice(Merchant merchant, int index) {
    }
}

