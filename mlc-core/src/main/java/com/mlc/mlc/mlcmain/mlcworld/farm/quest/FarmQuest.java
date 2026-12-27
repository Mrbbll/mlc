package com.mlc.mlc.mlcmain.mlcworld.farm.quest;

/**
 * 每日季节委托单模型（支持提交当季作物或当季渔获赚取高额赏金）。
 */
public record FarmQuest(
        int slotIndex,
        QuestKind kind,
        String targetId,
        String targetName,
        String itemModel,
        String colorHex,
        int requiredAmount,
        double rewardMoney,
        String requesterName,
        String flavorText
) {
    public enum QuestKind {
        CROP("农场作物"),
        FISH("季节渔获");

        private final String label;

        QuestKind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
}
