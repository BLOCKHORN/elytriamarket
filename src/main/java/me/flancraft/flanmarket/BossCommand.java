package me.flancraft.flanmarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class BossCommand implements CommandExecutor {

    private final FlanMarket plugin;

    public BossCommand(FlanMarket plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(Component.text("Solo jugadores pueden usar este comando.", NamedTextColor.RED));
            return true;
        }

        Player p = (Player) sender;

        // Subcomando de Administrador: /boss spawn
        if (args.length > 0 && args[0].equalsIgnoreCase("spawn")) {
            if (p.hasPermission("flanmarket.admin")) {
                p.sendMessage(Component.text("Iniciando spawn manual del Oso Bajista...", NamedTextColor.YELLOW));
                plugin.getEventsManager().handleDump(p, "ADMIN_FORCE", 0, -0.20); 
            } else {
                p.sendMessage(Component.text("No tienes permiso para forzar el spawn del boss.", NamedTextColor.RED));
            }
            return true;
        }

        // Subcomando de Administrador: /boss kill
        if (args.length > 0 && args[0].equalsIgnoreCase("kill")) {
            if (p.hasPermission("flanmarket.admin")) {
                p.sendMessage(Component.text("Eliminando al Oso Bajista del mapa...", NamedTextColor.YELLOW));
                plugin.getEventsManager().killBear();
            } else {
                p.sendMessage(Component.text("No tienes permiso para eliminar al boss.", NamedTextColor.RED));
            }
            return true;
        }

        // Comando general: /boss (Teleport)
        plugin.getEventsManager().teleportToBear(p);
        return true;
    }
}
