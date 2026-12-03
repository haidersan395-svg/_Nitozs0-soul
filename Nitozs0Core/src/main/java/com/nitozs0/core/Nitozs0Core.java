package com.nitozs0.core;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scoreboard.Team;
import java.util.*;

public final class Nitozs0Core extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private final Map<UUID,Integer> deaths = new HashMap<>();
    private final Map<UUID,String> teams = new HashMap<>();
    private final Map<String,ChatColor> colors = new HashMap<>();
    private final Map<String,UUID> leaders = new HashMap<>();
    private final Map<String,Set<UUID>> members = new HashMap<>();
    private final Set<String> banned = new HashSet<>(), mutedTeams = new HashSet<>(), disabledCreators = new HashSet<>();
    private final Set<UUID> mutedPlayers = new HashSet<>();
    private final Map<UUID,Set<UUID>> hiddenFrom = new HashMap<>();
    private final Map<UUID,UUID> pendingInvites = new HashMap<>();
    private NamespacedKey deathKey;

    @Override public void onEnable() {
        saveDefaultConfig();
        deathKey = new NamespacedKey(this,"soul_deaths");
        loadTeams();
        getServer().getPluginManager().registerEvents(this,this);
        Objects.requireNonNull(getCommand("soul")).setExecutor(this);
        Objects.requireNonNull(getCommand("team")).setExecutor(this);
        Objects.requireNonNull(getCommand("leave")).setExecutor(this);
        Objects.requireNonNull(getCommand("team")).setTabCompleter(this);
        Bukkit.getConsoleSender().sendMessage(ChatColor.GREEN + "================================");
        Bukkit.getConsoleSender().sendMessage(ChatColor.GREEN + "          N I T O Z S 0");
        Bukkit.getConsoleSender().sendMessage(ChatColor.GREEN + "       _Nitozs0 Core Plugin");
        Bukkit.getConsoleSender().sendMessage(ChatColor.GREEN + "================================");
        for (Player online : Bukkit.getOnlinePlayers()) {
            int stored = online.getPersistentDataContainer().getOrDefault(deathKey, PersistentDataType.INTEGER, 0);
            deaths.put(online.getUniqueId(), stored);
            updateName(online);
        }
    }

    @Override public void onDisable() { saveTeams(); saveConfig(); }

    private void loadTeams() {
        if (getConfig().getConfigurationSection("team-data") == null) return;
        for (String name : Objects.requireNonNull(getConfig().getConfigurationSection("team-data")).getKeys(false)) {
            String path = "team-data." + name;
            Set<UUID> ids = new HashSet<>();
            for (String raw : getConfig().getStringList(path + ".members")) {
                try { ids.add(UUID.fromString(raw)); } catch (IllegalArgumentException ignored) { }
            }
            if (ids.isEmpty()) continue;
            members.put(name, ids);
            ChatColor color = parseColor(getConfig().getString(path + ".color", "WHITE"));
            colors.put(name, color == null ? ChatColor.WHITE : color);
            String leader = getConfig().getString(path + ".leader", "");
            try { leaders.put(name, UUID.fromString(leader)); } catch (IllegalArgumentException ignored) { leaders.put(name, ids.iterator().next()); }
            for (UUID id : ids) teams.put(id, name);
        }
        banned.addAll(getConfig().getStringList("team-bans"));
    }

    private void saveTeams() {
        getConfig().set("team-data", null);
        getConfig().set("team-bans", new ArrayList<>(banned));
        for (String name : members.keySet()) {
            String path = "team-data." + name;
            getConfig().set(path + ".color", colors.getOrDefault(name, ChatColor.WHITE).name());
            UUID leader = leaders.get(name);
            if (leader != null) getConfig().set(path + ".leader", leader.toString());
            List<String> ids = members.get(name).stream().map(UUID::toString).toList();
            getConfig().set(path + ".members", ids);
        }
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player p=e.getEntity();
        int n=deaths.getOrDefault(p.getUniqueId(),0)+1;
        deaths.put(p.getUniqueId(),n);
        p.getPersistentDataContainer().set(deathKey,PersistentDataType.INTEGER,n);
        if(n>=3) {
            Bukkit.getScheduler().runTask(this,()->p.ban("Third death: permanent soul ban", (Date)null, "Nitozs0Core", true));
            Bukkit.broadcastMessage(ChatColor.DARK_RED+p.getName()+" has used all souls and was permanently banned.");
        } else {
            Bukkit.getScheduler().runTask(this,()->p.setGameMode(GameMode.SPECTATOR));
            p.sendMessage(ChatColor.AQUA+"You are now a spectator. Your team must complete the soul ritual to revive you.");
        }
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p=e.getPlayer();
        int stored=p.getPersistentDataContainer().getOrDefault(deathKey,PersistentDataType.INTEGER,0);
        deaths.put(p.getUniqueId(),stored);
        updateName(p);
        if(stored>0 && stored<3 && p.getGameMode()!=GameMode.SPECTATOR) p.setGameMode(GameMode.SPECTATOR);
        refreshTrades();
    }

    // Ritual: both items must be dropped beside the same Soul Fire block.
    @EventHandler public void onDrop(PlayerDropItemEvent e) {
        Item dropped = e.getItemDrop();
        final int[] ticks = {0};
        Bukkit.getScheduler().runTaskTimer(this, task -> {
            if (!dropped.isValid() || ++ticks[0] > 100) { task.cancel(); return; }
            if (tryRitual(dropped)) task.cancel();
        }, 2L, 2L);
    }

    private boolean tryRitual(Item trigger) {
        if (!trigger.isValid()) return false;
        Location at = trigger.getLocation();
        Block fire = null;
        World world = at.getWorld();
        if (world == null) return false;
        for (int x=-1; x<=1 && fire==null; x++)
            for (int y=-1; y<=1 && fire==null; y++)
                for (int z=-1; z<=1 && fire==null; z++) {
                    Block candidate = world.getBlockAt(at.getBlockX()+x, at.getBlockY()+y, at.getBlockZ()+z);
                    if (candidate.getType() == Material.SOUL_FIRE) fire = candidate;
                }
        if (fire == null) return false;

        Location center = fire.getLocation().add(.5,.5,.5);
        Collection<Entity> nearby = world.getNearbyEntities(center, 1.6, 1.6, 1.6);
        ItemStack required = null;
        ItemStack playerHead = null;
        for (Entity entity : nearby) if (entity instanceof Item item) {
            ItemStack stack = item.getItemStack();
            if (stack.getType() == Material.PLAYER_HEAD && stack.getItemMeta() instanceof SkullMeta skull && skull.getOwningPlayer() != null)
                playerHead = stack;
            if (stack.getType() == Material.HEAVY_CORE || stack.getType() == Material.NETHERITE_BLOCK)
                required = stack;
        }
        if (required == null || playerHead == null) return false;
        OfflinePlayer owner = ((SkullMeta) playerHead.getItemMeta()).getOwningPlayer();
        if (owner == null) return false;
        UUID targetId = owner.getUniqueId();
        int deathCount = deaths.getOrDefault(targetId, 0);
        if (deathCount < 1 || deathCount > 2) return false;
        Material expected = deathCount == 1 ? Material.HEAVY_CORE : Material.NETHERITE_BLOCK;
        if (required.getType() != expected) return false;
        Player dead = Bukkit.getPlayer(targetId);
        if (dead == null || dead.getGameMode() != GameMode.SPECTATOR) return false;
        Player ritualist = nearestPlayer(center, 8);
        if (ritualist == null || !canRevive(ritualist, targetId)) return false;

        for (Entity entity : nearby) if (entity instanceof Item item) {
            Material type = item.getItemStack().getType();
            if (type == expected || type == Material.PLAYER_HEAD) item.remove();
        }
        Location reviveAt = fire.getLocation().add(.5, 1, .5);
        world.strikeLightningEffect(reviveAt);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!dead.isOnline()) return;
            dead.teleport(reviveAt);
            dead.setGameMode(GameMode.SURVIVAL);
            dead.setHealth(Objects.requireNonNull(dead.getAttribute(Attribute.MAX_HEALTH)).getValue());
            dead.setFoodLevel(20);
            dead.setFireTicks(0);
            dead.sendMessage(ChatColor.GREEN + "Your team brought you back to life!");
            Bukkit.broadcastMessage(ChatColor.GOLD + dead.getName() + " has been revived (" + deathCount + "/2)." );
        }, 2L);
        return true;
    }
    private Player nearestPlayer(Location l,double r) {
        return l.getWorld().getNearbyEntities(l,r,r,r).stream().filter(Player.class::isInstance).map(Player.class::cast)
          .min(Comparator.comparingDouble(p->p.getLocation().distanceSquared(l))).orElse(null);
    }
    private boolean canRevive(Player p,UUID target) {
        if(p.isOp()) return true;
        String t=teams.get(target);
        return t!=null && t.equalsIgnoreCase(teams.getOrDefault(p.getUniqueId(),""));
    }

    // Infinite villager offers: reset uses and keep maxUses effectively unlimited.
    @EventHandler public void onTrade(TradeSelectEvent e) { makeInfinite(e.getMerchant()); }
    @EventHandler public void onTradeComplete(VillagerAcquireTradeEvent e) { makeInfinite(e.getEntity()); }
    @EventHandler public void onInteract(PlayerInteractEntityEvent e) {
        if(e.getRightClicked() instanceof AbstractVillager v) Bukkit.getScheduler().runTaskLater(this,()->makeInfinite(v),1L);
    }
    private void refreshTrades() {
        for(World w:Bukkit.getWorlds()) for(Entity ent:w.getEntities()) if(ent instanceof AbstractVillager v) makeInfinite(v);
    }
    private void makeInfinite(Merchant v) {
        List<MerchantRecipe> list=new ArrayList<>();
        for(MerchantRecipe r:v.getRecipes()) {
            r.setMaxUses(Integer.MAX_VALUE); r.setUses(0); list.add(r);
        }
        if(!list.isEmpty()) v.setRecipes(list);
    }

    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if(c.getName().equalsIgnoreCase("soul")) {
            if(!s.hasPermission("nitozs0.admin")) { s.sendMessage(ChatColor.RED+"No permission."); return true; }
            if(a.length==2 && a[0].equalsIgnoreCase("reset")) {
                if(a[1].equalsIgnoreCase("@a")) {
                    for(Player p:Bukkit.getOnlinePlayers()) resetSoul(p);
                    s.sendMessage(ChatColor.GREEN+"Soul counts reset for all online players."); return true;
                }
                Player p=Bukkit.getPlayerExact(a[1]);
                if(p==null) { s.sendMessage(ChatColor.RED+"Player must be online."); return true; }
                resetSoul(p); s.sendMessage(ChatColor.GREEN+"Reset souls for "+p.getName()); return true;
            }
            s.sendMessage(ChatColor.YELLOW+"/soul reset <player|@a>"); return true;
        }
        if(c.getName().equalsIgnoreCase("leave")) {
            if(a.length==1 && a[0].equalsIgnoreCase("team")) { leave(s); return true; }
            s.sendMessage(ChatColor.YELLOW+"/leave team"); return true;
        }
        if(c.getName().equalsIgnoreCase("team")) return teamCommand(s,a);
        return false;
    }
    private void resetSoul(Player p) {
        deaths.remove(p.getUniqueId());
        p.getPersistentDataContainer().set(deathKey,PersistentDataType.INTEGER,0);
        p.setGameMode(GameMode.SURVIVAL);
    }
    private boolean teamCommand(CommandSender sender,String[] a) {
        if(!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        if(a.length==0) { p.sendMessage(ChatColor.YELLOW+"/team create <name> <color> | invite <player> | accept | kick <player> | ban <player> | mute | muteplayer <player> | hide <player> | color <color> | private on/off | disable <player|all> | enable <player|all>"); return true; }
        String sub=a[0].toLowerCase(Locale.ROOT), team=teams.get(p.getUniqueId());
        if(sub.equals("create") && a.length>=3) {
            if(getConfig().getBoolean("teams.private", false) || disabledCreators.contains("*") || disabledCreators.contains(p.getName().toLowerCase(Locale.ROOT))) { p.sendMessage(ChatColor.RED+"Team creation is disabled for you."); return true; }
            if(team!=null) { p.sendMessage(ChatColor.RED+"Leave your current team first."); return true; }
            String name=a[1]; ChatColor color=parseColor(a[2]);
            if(color==null) { p.sendMessage(ChatColor.RED+"Unknown color."); return true; }
            if(members.containsKey(name)) { p.sendMessage(ChatColor.RED+"That team already exists."); return true; }
            members.put(name,new HashSet<>(Set.of(p.getUniqueId()))); colors.put(name,color); leaders.put(name,p.getUniqueId()); teams.put(p.getUniqueId(),name);
            updateAllNames(); p.sendMessage(ChatColor.GREEN+"Created team "+color+"["+name+"]"); return true;
        }
        if(sub.equals("accept")) {
            UUID inviter=pendingInvites.remove(p.getUniqueId());
            if(inviter==null) { p.sendMessage(ChatColor.RED+"No pending invite."); return true; }
            String t=teams.get(inviter);
            if(t==null || banned.contains(t+":"+p.getUniqueId())) { p.sendMessage(ChatColor.RED+"Invite invalid or you are banned."); return true; }
            if(team!=null) leave(p);
            members.get(t).add(p.getUniqueId()); teams.put(p.getUniqueId(),t); updateAllNames(); p.sendMessage(ChatColor.GREEN+"Joined "+t); return true;
        }
        if(sub.equals("invite") && a.length>=2 && team!=null) {
            Player target=Bukkit.getPlayerExact(a[1]); if(target==null) return fail(p,"Player not found.");
            pendingInvites.put(target.getUniqueId(),p.getUniqueId()); target.sendMessage(ChatColor.GREEN+"Invited to team "+team+". Use /team accept."); return true;
        }
        if(sub.equals("color") && a.length>=2 && team!=null && isLeader(p,team)) {
            ChatColor cc=parseColor(a[1]); if(cc==null) return fail(p,"Unknown color.");
            colors.put(team,cc); updateAllNames(); return true;
        }
        if((sub.equals("kick")||sub.equals("ban")) && a.length>=2 && team!=null && isLeader(p,team)) {
            Player target=Bukkit.getPlayerExact(a[1]); if(target==null || !team.equals(teams.get(target.getUniqueId()))) return fail(p,"Player is not in your team.");
            if(sub.equals("ban")) banned.add(team+":"+target.getUniqueId());
            members.get(team).remove(target.getUniqueId()); teams.remove(target.getUniqueId()); updateName(target); target.sendMessage(ChatColor.RED+"You were "+sub+"ned from "+team); return true;
        }
        if(sub.equals("mute") && team!=null && isLeader(p,team)) { if(!mutedTeams.add(team)) mutedTeams.remove(team); p.sendMessage("Team chat mute: "+mutedTeams.contains(team)); return true; }
        if(sub.equals("muteplayer") && a.length>=2 && team!=null && isLeader(p,team)) {
            Player target=Bukkit.getPlayerExact(a[1]); if(target==null || !team.equals(teams.get(target.getUniqueId()))) return fail(p,"Member not found.");
            if(!mutedPlayers.add(target.getUniqueId())) mutedPlayers.remove(target.getUniqueId()); return true;
        }
        if(sub.equals("hide") && a.length>=2 && team!=null && isLeader(p,team)) {
            Player target=Bukkit.getPlayerExact(a[1]); if(target==null || !team.equals(teams.get(target.getUniqueId()))) return fail(p,"Member not found.");
            hiddenFrom.computeIfAbsent(target.getUniqueId(),k->new HashSet<>()).add(p.getUniqueId());
            p.hidePlayer(this,target); return true;
        }
        if(sub.equals("private") && p.isOp()) {
            boolean lock = a.length < 2 || a[1].equalsIgnoreCase("on");
            getConfig().set("teams.private", lock); saveConfig();
            p.sendMessage(ChatColor.GREEN + "Team creation locked: " + lock); return true;
        }
        if(sub.equals("public") && p.isOp()) {
            getConfig().set("teams.private", false); saveConfig();
            p.sendMessage(ChatColor.GREEN + "Team creation is now public."); return true;
        }
        if((sub.equals("disable")||sub.equals("despale")) && a.length>=2 && p.isOp()) {
            if(a[1].equalsIgnoreCase("all")) disabledCreators.add("*"); else disabledCreators.add(a[1].toLowerCase());
            return true;
        }
        if(sub.equals("enable") && a.length>=2 && p.isOp()) {
            if(a[1].equalsIgnoreCase("all")) disabledCreators.remove("*"); else disabledCreators.remove(a[1].toLowerCase());
            return true;
        }
        if(sub.equals("chat") && team!=null && a.length>=2) {
            if(mutedTeams.contains(team)) return fail(p,"Team chat is disabled.");
            if(mutedPlayers.contains(p.getUniqueId())) return fail(p,"You are muted in team chat.");
            String message=String.join(" ",Arrays.copyOfRange(a,1,a.length));
            for(UUID id:members.getOrDefault(team,Set.of())) {
                Player member=Bukkit.getPlayer(id);
                if(member!=null) member.sendMessage(colors.getOrDefault(team,ChatColor.WHITE)+"["+team+"] "+p.getName()+ChatColor.GRAY+": "+message);
            }
            return true;
        }
        return fail(p,"Invalid command or insufficient permissions.");
    }
    private boolean isLeader(Player p,String t) { return p.isOp() || p.getUniqueId().equals(leaders.get(t)); }
    private boolean fail(Player p,String m) { p.sendMessage(ChatColor.RED+m); return true; }
    private void leave(CommandSender s) {
        if(!(s instanceof Player p)) return;
        String t=teams.remove(p.getUniqueId()); if(t==null) { p.sendMessage(ChatColor.RED+"You are not in a team."); return; }
        Set<UUID> teamMembers = members.get(t);
        if(teamMembers != null) teamMembers.remove(p.getUniqueId());
        if(teamMembers == null || teamMembers.isEmpty()) { members.remove(t); colors.remove(t); leaders.remove(t); }
        else if(p.getUniqueId().equals(leaders.get(t))) leaders.put(t, teamMembers.iterator().next());
        updateName(p); updateAllNames(); p.sendMessage(ChatColor.YELLOW+"You left "+t);
    }
    private void updateAllNames() { for(Player p:Bukkit.getOnlinePlayers()) updateName(p); }
    private void updateName(Player p) {
        String teamName = teams.get(p.getUniqueId());
        ChatColor color = teamName == null ? ChatColor.WHITE : colors.getOrDefault(teamName, ChatColor.WHITE);
        String prefix = teamName == null ? "" : color + "[" + teamName + "] " + ChatColor.RESET;
        p.setDisplayName(prefix + p.getName());
        p.setPlayerListName(prefix + p.getName());
        // Scoreboard team is used only for the overhead nametag; no sidebar/objective is created.
        org.bukkit.scoreboard.Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        String internal = "nz" + p.getUniqueId().toString().replace("-", "").substring(0, 14);
        org.bukkit.scoreboard.Team old = board.getTeam(internal);
        if (old != null) old.unregister();
        if (teamName != null) {
            org.bukkit.scoreboard.Team tag = board.registerNewTeam(internal);
            tag.setPrefix(color + "[" + teamName + "] " + ChatColor.RESET);
            tag.addEntry(p.getName());
        }
    }
    @EventHandler public void onChat(AsyncPlayerChatEvent e) {
        Player p=e.getPlayer();
        if(mutedPlayers.contains(p.getUniqueId())) {
            e.setCancelled(true);
            Bukkit.getScheduler().runTask(this, () -> p.sendMessage(ChatColor.RED + "You are muted."));
        }
    }
    private ChatColor parseColor(String s) {
        try { return ChatColor.valueOf(s.toUpperCase(Locale.ROOT)); } catch(Exception ex) { return null; }
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args) {
        if(c.getName().equalsIgnoreCase("team") && args.length==1) return Arrays.asList("create","invite","accept","kick","ban","color","mute","muteplayer","hide","private","public","disable","despale","enable","chat");
        return Collections.emptyList();
    }
}