package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import java.sql.SQLException;
import javax.sql.DataSource;
import java.util.*;
import java.util.logging.*;
import com.google.gson.Gson;

final class LivestockStore {
    record Animal(UUID id,String world,int plot,int x,int y,int z,FarmSupply type,boolean housed,
                  long day,int feed,int goods) {
        Animal {
            // Convert unclaimed dog rewards from old saves back to unused feed once.
            if (type==FarmSupply.DOG && goods>0) {
                feed=Math.min(8,feed+goods);
                goods=0;
            }
            if (!type.animal() || !type.accepts(housed ? type.home : null) || (housed && type.home==null)
                    || feed<0 || feed>8 || goods<0 || goods>8) throw new IllegalArgumentException("Invalid livestock");
        }

        Animal advance(long today) {
            if (today<=day) return this;
            if (type==FarmSupply.DOG) {
                int eaten=(int)Math.min(today-day,feed);
                return new Animal(id,world,plot,x,y,z,type,housed,today,feed-eaten,0);
            }
            int made=(int)Math.min(today-day,Math.min(feed,8-goods));
            return new Animal(id,world,plot,x,y,z,type,housed,today,feed-made,goods+made);
        }
        Animal withStock(int food,int output) {
            return new Animal(id,world,plot,x,y,z,type,housed,day,food,output);
        }
        boolean in(FarmStructure s) {
            return housed && x==s.x() && y==s.y() && z==s.z() && world.equals(s.world()) && type.home==s.kind();
        }
    }

    private final DataSource source;
    private static final Gson JSON=new Gson();
    private final Map<UUID,Animal> animals=new HashMap<>();

    LivestockStore(DataSource source) throws SQLException {
        this.source=source;
        try (var conn=source.getConnection();var st=conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS farm_livestock (id TEXT PRIMARY KEY, state TEXT NOT NULL)");
            try (var rows=st.executeQuery("SELECT state FROM farm_livestock")) {
                while (rows.next()) {
                    Animal a=JSON.fromJson(rows.getString(1),Animal.class);
                    animals.put(a.id(),a);
                }
            }
        }
    }

    Collection<Animal> all() { return Collections.unmodifiableCollection(animals.values()); }
    Animal get(UUID id) { return animals.get(id); }
    Animal resident(FarmStructure s) {
        for (var a:animals.values()) if (a.in(s)) return a;
        return null;
    }
    boolean save(Animal old,Animal next) {
        UUID id=old!=null ? old.id() : next.id();
        if (animals.get(id)!=old || (next!=null && !next.id().equals(id))) return false;
        if (old==null) {
            int count=0;
            for (var a:animals.values()) {
                if (!a.world().equals(next.world())) continue;
                if (a.plot()==next.plot() && ++count>=24) return false;
                if (a.x()==next.x() && a.y()==next.y() && a.z()==next.z()) return false;
            }
        }
        String sql=next==null ? "DELETE FROM farm_livestock WHERE id=?" :
                "INSERT OR REPLACE INTO farm_livestock(id,state) VALUES(?,?)";
        try (var conn=source.getConnection();var ps=conn.prepareStatement(sql)) {
            ps.setString(1,id.toString());
            if (next!=null) ps.setString(2,JSON.toJson(next));
            if (ps.executeUpdate()!=1) return false;
            if (next==null) animals.remove(id);
            else animals.put(id,next);
            return true;
        } catch(SQLException ex) {
            Logger.getLogger("mlcworld").log(Level.SEVERE,"保存养殖记录失败",ex);
            return false;
        }
    }
}
