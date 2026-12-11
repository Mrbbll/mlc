/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.mlc.mlcbot.navigation.baritone;

import com.mlc.mlcbot.navigation.BotNavigator.Cell;

/** Baritone path node adapted to the Paper navigator's immutable cell and goal estimate. */
public final class PathNode {
    public final Cell cell;
    public final double estimatedCostToGoal;
    public double cost = ActionCosts.COST_INF;
    public double combinedCost;
    public PathNode previous;
    public com.mlc.mlcbot.navigation.BotNavigator.Action action = com.mlc.mlcbot.navigation.BotNavigator.Action.WALK;
    public int heapPosition = -1;

    public PathNode(Cell cell, double estimate) {
        if (!Double.isFinite(estimate)) throw new IllegalArgumentException("Invalid path estimate");
        this.cell = cell;
        this.estimatedCostToGoal = estimate;
    }
    public boolean isOpen() { return heapPosition != -1; }
}
