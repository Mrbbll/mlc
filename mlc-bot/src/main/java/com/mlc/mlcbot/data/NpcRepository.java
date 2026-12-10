package com.mlc.mlcbot.data;

import java.io.IOException;
import java.util.Map;
import java.util.logging.Logger;

/** Persistence boundary for NPC definitions. */
public interface NpcRepository {
    Map<String, NpcData.Npc> load(Logger logger);
    void save(NpcData.Npc npc) throws IOException;
    void delete(String name) throws IOException;
}
