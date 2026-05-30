/*
    This file is part of the HeavenMS MapleStory Server, commands OdinMS-based
    Copyleft (L) 2016 - 2019 RonanLana

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as
    published by the Free Software Foundation version 3 as published by
    the Free Software Foundation. You may not use, modify or distribute
    this program under any other version of the GNU Affero General Public
    License.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package client.command.commands.gm0;

import client.AutoLootMode;
import client.Character;
import client.Client;
import client.command.Command;

public class AutolootCommand extends Command {
    {
        setDescription("Set autoloot mode: off, auto, or vac.");
    }

    @Override
    public void execute(Client c, String[] params) {
        Character player = c.getPlayer();
        if (params.length < 1) {
            player.yellowMessage("Autoloot is currently " + player.getAutoLootMode().getCommandName() + ".");
            player.yellowMessage("Syntax: @autoloot <off|auto|vac>");
            return;
        }

        AutoLootMode mode = AutoLootMode.fromCommandName(params[0]);
        if (mode == null) {
            player.yellowMessage("Syntax: @autoloot <off|auto|vac>");
            return;
        }

        player.setAutoLootMode(mode);
        player.yellowMessage("Autoloot mode set to " + mode.getCommandName() + ".");
    }
}
