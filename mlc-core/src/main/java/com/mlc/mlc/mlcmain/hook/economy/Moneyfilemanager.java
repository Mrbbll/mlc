package com.mlc.mlc.mlcmain.hook.economy;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.mlc.mlc.Mlc.instance;

public class Moneyfilemanager {
    public record RankedBalance(String uuid, String name, double balance) {}
    public record BalanceRanking(int totalPlayers, List<RankedBalance> players) {}

    private static HikariDataSource dataSource;
    private final Plugin plugin = instance;
    private final String dbName = "money_data";
    private HikariConfig config = new HikariConfig();
    public static Map<UUID, Double> playermoneyMap = new HashMap<>();

    public Moneyfilemanager() throws SQLException {
        moneyfilecreater();
    }
    public void moneyfilecreater() throws SQLException {
        try {

            // 数据库文件
            File databaseFile = new File(plugin.getDataFolder(),  dbName+ ".db");

            // HikariCP 配置
            config.setJdbcUrl("jdbc:sqlite:" + databaseFile.getAbsolutePath());
            config.setDriverClassName("org.sqlite.JDBC");
            config.setLeakDetectionThreshold(60000);
            dataSource = new HikariDataSource(config);
        } catch (Exception e) {
            plugin.getLogger().severe("\n\nHikariCP初始化失败: " + e.getMessage() + "\n\n");
        }

        //连接数据库
        if (dataSource != null) {
            try (Connection connection = dataSource.getConnection();
                 ) {
                createTables(connection);
                plugin.getLogger().info("\n\n数据库表连接完成\n\n");
            }
        }

        //初始化

        moneyfileload();
    }

    private void createTables(Connection connection) {
        try {
            // 创建玩家货币表
            //player_uuid player_name money
            Statement statement = connection.createStatement();
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS money_data (player_uuid VARCHAR(36) PRIMARY KEY, player_name VARCHAR(16), money REAL)
                    """);

            String index = "CREATE INDEX IF NOT EXISTS idx_player_uuid ON money_data (player_uuid)";
            statement.executeUpdate(index);
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS buyback_daily (player_uuid TEXT NOT NULL, product TEXT NOT NULL, day TEXT NOT NULL, amount INTEGER NOT NULL, PRIMARY KEY (player_uuid, product, day))");

            plugin.getLogger().info("\n\n数据库表创建完成\n\n");
        } catch (SQLException e) {
            plugin.getLogger().severe("\n\n数据库表创建失败: " + e.getMessage() + "\n\n");
        }
    }

    public static void moneyfileload(){
        String query = "SELECT player_uuid, money FROM money_data";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(query);
             ResultSet resultSet = statement.executeQuery()){

            // 从数据库加载玩家货币数据
            while (resultSet.next()) {
                UUID playerUUID = UUID.fromString(resultSet.getString("player_uuid"));
                double money = resultSet.getDouble("money");
                playermoneyMap.put(playerUUID, money);
            }
        } catch (SQLException e) {
            instance.getLogger().severe("\n\n数据库加载玩家货币数据失败: " + e.getMessage() + "\n\n");
        }

    }
    public static String getTopPlayers(){
        String query = "SELECT player_uuid, player_name, money FROM money_data ORDER BY money DESC LIMIT 5";
        StringBuilder topPlayers = new StringBuilder();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(query);
             ResultSet resultSet = statement.executeQuery()){

            // 从数据库加载玩家货币数据
            while (resultSet.next()) {
                UUID playerUUID = UUID.fromString(resultSet.getString("player_uuid"));
                String playerName = resultSet.getString("player_name");
                double money = resultSet.getDouble("money");
                topPlayers.append(playerName).append(" ---------- ").append(money).append("\n");
            }
        } catch (SQLException e) {
            instance.getLogger().severe("\n\n数据库加载玩家货币数据失败: " + e.getMessage() + "\n\n");
        }
        return topPlayers.toString();
    }

    /** 同一条只读查询返回总账户数和前几名，包含已存档的离线账户。 */
    public static BalanceRanking getBalanceRanking(int limit) throws SQLException {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        String query = """
                SELECT player_uuid,
                       COALESCE(NULLIF(TRIM(player_name), ''), player_uuid) AS display_name,
                       money, COUNT(*) OVER () AS total_players
                FROM money_data
                WHERE money BETWEEN ? AND ?
                ORDER BY money DESC, display_name ASC, player_uuid ASC
                LIMIT ?
                """;
        List<RankedBalance> players = new ArrayList<>();
        int totalPlayers = 0;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            // 排除旧库中缺失或无法作为 JSON 数字返回的余额。
            statement.setDouble(1, -Double.MAX_VALUE);
            statement.setDouble(2, Double.MAX_VALUE);
            statement.setInt(3, limit);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    totalPlayers = rows.getInt("total_players");
                    players.add(new RankedBalance(rows.getString("player_uuid"), rows.getString("display_name"),
                            rows.getDouble("money")));
                }
            }
        }
        return new BalanceRanking(totalPlayers, List.copyOf(players));
    }

    public static double getPlayerMoney(UUID playerUUID) {
        if(!hasPlayer(playerUUID)){
            createPlayer(playerUUID, playerUUID.toString());
        }
        return playermoneyMap.getOrDefault(playerUUID, 0.0);
    }

    public static void setPlayerMoney(UUID playerUUID, double money) {
        trySetPlayerMoney(playerUUID, money);
    }

    public static boolean trySetPlayerMoney(UUID playerUUID, double money) {
        // 保存到数据库
        if (!Double.isFinite(money)) return false;
        money = java.math.BigDecimal.valueOf(money).setScale(2, java.math.RoundingMode.HALF_UP).doubleValue();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
        ){
            OfflinePlayer player = instance.getServer().getOfflinePlayer(playerUUID);
            String update = "UPDATE money_data SET player_name = '" + player.getName() + "', money = " + money + " WHERE player_uuid = '" + playerUUID + "'";
            if (statement.executeUpdate(update) != 1) return false;
            playermoneyMap.put(playerUUID, money);
            return true;
        } catch (SQLException e) {
            instance.getLogger().severe("\n\n数据库保存玩家货币数据失败: " + e.getMessage() + "\n\n");
            return false;
        }
    }

    /** 仅在余额充足且数据库更新成功时扣款。 */
    public static boolean withdrawBalance(UUID playerUUID, double amount) {
        if (!Double.isFinite(amount) || amount <= 0 || !hasPlayer(playerUUID)) return false;
        String sql = "UPDATE money_data SET money = ROUND(money - ?, 2) WHERE player_uuid = ? AND money >= ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setDouble(1, amount);
            statement.setString(2, playerUUID.toString());
            statement.setDouble(3, amount);
            if (statement.executeUpdate() != 1) return false;
            playermoneyMap.put(playerUUID, java.math.BigDecimal.valueOf(playermoneyMap.get(playerUUID)).subtract(java.math.BigDecimal.valueOf(amount)).doubleValue());
            return true;
        } catch (SQLException e) {
            instance.getLogger().severe("余额扣款失败: " + e.getMessage());
            return false;
        }
    }

    /** 存入实体货币，数据库成功更新后才更新内存余额。 */
    public static boolean depositFromWallet(UUID playerUUID, int amount) {
        if (amount <= 0 || !hasPlayer(playerUUID)) return false;
        String sql = "UPDATE money_data SET money = ROUND(money + ?, 2) WHERE player_uuid = ? AND money <= ? RETURNING money";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, amount);
            statement.setString(2, playerUUID.toString());
            statement.setInt(3, Integer.MAX_VALUE - amount);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return false;
                double balance = result.getDouble(1);
                result.close();
                playermoneyMap.put(playerUUID, balance);
                return true;
            }
        } catch (SQLException e) {
            instance.getLogger().severe("钱包存款失败: " + e.getMessage());
            return false;
        }
    }

    public record BuybackResult(int regularAmount, int reducedAmount, double payment) {}

    public static int buybackCount(UUID player, String product, String day) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT amount FROM buyback_daily WHERE player_uuid = ? AND product = ? AND day = ?")) {
            statement.setString(1, player.toString());
            statement.setString(2, product);
            statement.setString(3, day);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    /** 余额与每日计数在同一事务中提交；失败时调用方不得移除物品。 */
    public static BuybackResult buyback(UUID player, String product, String day, int amount,
                                        int limit, double price, double reducedPrice) throws SQLException {
        if (amount <= 0 || !hasPlayer(player)) throw new SQLException("无效的出售数量或账户");
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                int previous = 0;
                try (PreparedStatement select = connection.prepareStatement("SELECT amount FROM buyback_daily WHERE player_uuid = ? AND product = ? AND day = ?")) {
                    select.setString(1, player.toString()); select.setString(2, product); select.setString(3, day);
                    try (ResultSet result = select.executeQuery()) { if (result.next()) previous = result.getInt(1); }
                }
                int regular = Math.min(amount, Math.max(0, limit - previous));
                int reduced = amount - regular;
                double payment = java.math.BigDecimal.valueOf(price).multiply(java.math.BigDecimal.valueOf(regular))
                        .add(java.math.BigDecimal.valueOf(reducedPrice).multiply(java.math.BigDecimal.valueOf(reduced))).doubleValue();
                if (!Double.isFinite(payment)) throw new SQLException("出售金额无效");
                double balance;
                try (PreparedStatement update = connection.prepareStatement("UPDATE money_data SET money = ROUND(money + ?, 2) WHERE player_uuid = ? AND money <= ? RETURNING money")) {
                    update.setDouble(1, payment); update.setString(2, player.toString()); update.setDouble(3, Integer.MAX_VALUE - payment);
                    try (ResultSet result = update.executeQuery()) {
                        if (!result.next()) throw new SQLException("账户不存在或余额超过上限");
                        balance = result.getDouble(1);
                    }
                }
                try (PreparedStatement update = connection.prepareStatement("INSERT INTO buyback_daily (player_uuid, product, day, amount) VALUES (?, ?, ?, ?) ON CONFLICT(player_uuid, product, day) DO UPDATE SET amount = excluded.amount")) {
                    update.setString(1, player.toString()); update.setString(2, product); update.setString(3, day);
                    update.setInt(4, (int) Math.min((long) limit, (long) previous + amount));
                    update.executeUpdate();
                }
                connection.commit();
                playermoneyMap.put(player, balance);
                return new BuybackResult(regular, reduced, payment);
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    public static boolean hasPlayer(UUID playerUUID) {
        return playermoneyMap.containsKey(playerUUID);
    }

    public static boolean createPlayer(UUID playerUUID, String playerName) {
        if (hasPlayer(playerUUID)) {
            return false;
        }
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
        ){
            String insert = "INSERT INTO money_data (player_uuid, player_name, money) VALUES ('" + playerUUID + "', '" + playerName + "', 0)";
            statement.executeUpdate(insert);
            playermoneyMap.put(playerUUID, 0.0);
            return true;
        } catch (SQLException e) {
            instance.getLogger().severe("\n\n数据库创建玩家货币数据失败: " + e.getMessage() + "\n\n");
            return false;
        }
    }
}

