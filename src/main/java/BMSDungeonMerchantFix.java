import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import io.lumine.mythic.bukkit.MythicBukkit;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import java.util.*;

/** Sync only HellDungeon merchant2 selections; vanilla owns payment and delivery. */
public final class BMSDungeonMerchantFix extends JavaPlugin implements Listener {
 private record Choice(Merchant merchant,int index){}
 private final Map<UUID,Choice> choices=new HashMap<>();
 private int repairs,blocked;
 public void onEnable(){Bukkit.getPluginManager().registerEvents(this,this);getLogger().info("HellDungeon merchant selection sync and purchase guard enabled.");}
 private boolean applicable(Merchant merchant){
  if(!(merchant instanceof Entity e))return false;
  return MythicBukkit.inst().getMobManager().getActiveMob(e.getUniqueId()).map(m->m.getType().getInternalName().equals("merchant2")).orElse(false);
 }
 private Choice choice(Player p,MerchantInventory inv){
  Choice c=choices.get(p.getUniqueId());return c!=null&&c.merchant.equals(inv.getMerchant())?c:null;
 }
 private boolean valid(Choice c){return c!=null&&c.index>=0&&c.index<c.merchant.getRecipeCount();}
 private boolean same(ItemStack a,ItemStack b){return a!=null&&b!=null&&a.getAmount()==b.getAmount()&&a.isSimilar(b);}
 private boolean sameRecipe(MerchantRecipe a,MerchantRecipe b){
  if(!same(a.getResult(),b.getResult()))return false;
  var x=a.getIngredients();var y=b.getIngredients();
  if(x.size()!=y.size())return false;
  for(int i=0;i<x.size();i++)if(!same(x.get(i),y.get(i)))return false;
  return true;
 }
 private void sync(Player player,MerchantInventory inv,Choice c){
  if(!valid(c)||player.getOpenInventory().getTopInventory()!=inv)return;
  try{
   // Public native API verified on the installed 26.2 fork; no private field names.
   Object container=inv.getClass().getMethod("getInventory").invoke(inv);
   container.getClass().getMethod("setSelectionHint",int.class).invoke(container,c.index);
  }catch(ReflectiveOperationException ex){throw new IllegalStateException("26.2 merchant selection API unavailable",ex);}
 }
 private void refresh(Player player,MerchantInventory inv,Choice c){
  Bukkit.getScheduler().runTask(this,()->{if(player.isOnline()&&player.getOpenInventory().getTopInventory()==inv){sync(player,inv,c);player.updateInventory();}});
 }
 @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void selected(TradeSelectEvent e){
  if(!(e.getWhoClicked() instanceof Player p)||!applicable(e.getMerchant()))return;
  Choice c=new Choice(e.getMerchant(),e.getIndex());if(!valid(c))return;
  choices.put(p.getUniqueId(),c);refresh(p,e.getInventory(),c);
 }
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void click(InventoryClickEvent e){
  if(e.getRawSlot()!=2||!(e.getWhoClicked() instanceof Player p)||!(e.getView().getTopInventory() instanceof MerchantInventory inv)||!applicable(inv.getMerchant()))return;
  Choice c=choice(p,inv);
  if(!valid(c)){e.setCancelled(true);p.updateInventory();return;}
  ItemStack clicked=e.getCurrentItem();e.setCancelled(true);sync(p,inv,c);
  MerchantRecipe expected=c.merchant.getRecipe(c.index);
  if(!same(clicked,expected.getResult())||!same(inv.getItem(2),expected.getResult())){
   repairs++;refresh(p,inv,c);
  }else e.setCancelled(false);
 }
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void purchase(PlayerPurchaseEvent e){
  if(!applicable(e.getMerchant()))return;
  Player p=e.getPlayer();Choice c=choices.get(p.getUniqueId());
  if(!valid(c)||!c.merchant.equals(e.getMerchant())||!sameRecipe(e.getTrade(),c.merchant.getRecipe(c.index))){
   e.setCancelled(true);blocked++;
   if(p.getOpenInventory().getTopInventory() instanceof MerchantInventory inv&&valid(c))refresh(p,inv,c);
   getLogger().warning("Blocked mismatched HellDungeon purchase before payment; selected row="+(c==null?"unknown":c.index));
  }
 }
 @EventHandler public void opened(InventoryOpenEvent e){
  if(e.getPlayer() instanceof Player p&&e.getInventory() instanceof MerchantInventory inv&&applicable(inv.getMerchant()))choices.put(p.getUniqueId(),new Choice(inv.getMerchant(),0));
 }
 @EventHandler public void closed(InventoryCloseEvent e){choices.remove(e.getPlayer().getUniqueId());}
 @EventHandler public void quit(PlayerQuitEvent e){choices.remove(e.getPlayer().getUniqueId());}
 public boolean onCommand(CommandSender s,Command c,String label,String[] args){
  if(args.length>0&&args[0].equalsIgnoreCase("inspect")){
   for(String id:List.of("ForgemasterHammer","DemonicChestplate","NecromancerHelmet","KnightBoots")){
    var def=MythicBukkit.inst().getItemManager().getItem(id).orElseThrow();
    var item=io.lumine.mythic.bukkit.BukkitAdapter.adapt(def.generateItemStack(1));
    var meta=item.getItemMeta();var lore=meta.hasLore()?meta.getLore():List.<String>of();
    s.sendMessage("ITEMCHECK "+id+" unresolved="+lore.stream().filter(v->v.contains("<stat.")||v.contains("<item.stat.")).count()+" equipment="+(meta.hasEquippable()?meta.getEquippable().getModel():"none"));
    for(String line:lore)if(line.contains("Attack Damage")||line.contains("<item.stat.")||line.contains("Regeneration")||line.contains("Critical")||line.contains("Bonus Damage"))s.sendMessage(line);
   }
   return true;
  }
  s.sendMessage("BMSDungeonMerchantFix | scoped to merchant2 | selection repairs="+repairs+" | blocked mismatches="+blocked);return true;}
}
