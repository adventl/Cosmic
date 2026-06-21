package client.command.commands.gm5;

import client.Client;
import client.command.Command;
import server.maps.nav.debug.NavGraphDebugService;

public final class NavDebugCommand extends Command {
    private static final String SYNTAX = "Syntax: !navdebug <on|off|status|reload>";

    {
        setDescription("Inspect the current map's navigation graph.");
    }

    @Override
    public void execute(Client client, String[] params) {
        if (params.length != 1) {
            client.getPlayer().yellowMessage(SYNTAX);
            return;
        }

        NavGraphDebugService service = NavGraphDebugService.getInstance();
        switch (params[0]) {
            case "on" -> service.enable(client);
            case "off" -> service.disable(client);
            case "status" -> service.status(client);
            case "reload" -> service.reload(client);
            default -> client.getPlayer().yellowMessage(SYNTAX);
        }
    }
}
