/*
	This file is part of the OdinMS Maple Story Server
    Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
		       Matthias Butz <matze@odinms.de>
		       Jan Christian Meyer <vimes@odinms.de>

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
package net.server.channel.handlers;

import client.Client;
import client.Character;
import net.packet.InPacket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import server.maps.MapleMap;
import tools.PacketCreator;
import tools.exceptions.EmptyMovementException;

public final class MovePlayerHandler extends AbstractMovementPacketHandler {
    private static final Logger log = LoggerFactory.getLogger(MovePlayerHandler.class);

    @Override
    public final void handlePacket(InPacket p, Client c) {
        log.info("MovePlayerHandler.handlePacket");
        p.skip(9);
        try {   // thanks Sa for noticing empty movement sequences crashing players
            int movementDataStart = p.getPosition();
            updatePosition(p, c.getPlayer(), 0);
            long movementDataLength = p.getPosition() - movementDataStart; //how many bytes were read by updatePosition
            p.seek(movementDataStart);

            Character player = c.getPlayer();
            MapleMap map = player.getMap();
            map.movePlayer(player, player.getPosition());
            if (player.isHidden()) {
                map.broadcastGMMessage(player, PacketCreator.movePlayer(player.getId(), p, movementDataLength), false);
            } else {
                map.broadcastMessage(player, PacketCreator.movePlayer(player.getId(), p, movementDataLength), false);
            }
            map.runAutoLoot(player);
        } catch (EmptyMovementException e) {
        }
    }
}
