package com.mlc.mlcbot.navigation.baritone;

import com.mlc.mlcbot.navigation.BotNavigator.Cell;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BinaryHeapOpenSetTest {
    @Test void decreaseKeyAndRemovalMaintainOrderingAndNodeState() {
        BinaryHeapOpenSet heap = new BinaryHeapOpenSet(2);
        PathNode first = new PathNode(new Cell(0, 0, 0), 0);
        PathNode second = new PathNode(new Cell(1, 0, 0), 0);
        PathNode third = new PathNode(new Cell(2, 0, 0), 0);
        first.combinedCost = 4; second.combinedCost = 9; third.combinedCost = 6;
        heap.insert(first); heap.insert(second); heap.insert(third);
        second.combinedCost = 1;
        heap.update(second);
        assertSame(second, heap.removeLowest());
        assertFalse(second.isOpen());
        assertSame(first, heap.removeLowest());
        assertSame(third, heap.removeLowest());
        assertTrue(heap.isEmpty());
    }
}
