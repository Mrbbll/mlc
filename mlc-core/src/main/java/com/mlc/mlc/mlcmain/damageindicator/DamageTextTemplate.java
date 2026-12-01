package com.mlc.mlc.mlcmain.damageindicator;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * 预编译的伤害文本模板：仅在加载配置时解析一次 MiniMessage，
 * 运行时直接使用 {@link Component#text(String, Style)} 拼接伤害数值。
 */
final class DamageTextTemplate {
    private static final String SENTINEL = "\u0000DMG\u0000";
    private static final Style BOLD_STYLE = Style.style(TextDecoration.BOLD);

    private record Segment(String text, Style style) {
    }

    private record Variant(
            boolean hasPlaceholder,
            Component staticComponent,
            String singlePrefix,
            Component prefix,
            Style damageStyle,
            Component suffix
    ) {
        Component render(String damageText) {
            if (!hasPlaceholder) {
                return staticComponent;
            }
            if (singlePrefix != null) {
                return Component.text(singlePrefix + damageText, damageStyle);
            }
            Component damage = Component.text(damageText, damageStyle);
            if (prefix == null && suffix == null) {
                return damage;
            }
            if (suffix == null) {
                return Component.empty().append(prefix).append(damage);
            }
            if (prefix == null) {
                return Component.empty().append(damage).append(suffix);
            }
            return Component.empty().append(prefix).append(damage).append(suffix);
        }
    }

    private final Variant normal;
    private final Variant critical;

    private DamageTextTemplate(Variant normal, Variant critical) {
        this.normal = normal;
        this.critical = critical;
    }

    static DamageTextTemplate compile(String miniMessageFormat, MiniMessage miniMessage) {
        String safeFormat = miniMessageFormat == null ? "" : miniMessageFormat;
        Component parsed = miniMessage.deserialize(safeFormat.replace("<damage>", SENTINEL));

        List<Segment> prefixSegments = new ArrayList<>();
        List<Segment> suffixSegments = new ArrayList<>();
        Style[] damageStyle = {null};
        flatten(parsed, Style.empty(), prefixSegments, suffixSegments, damageStyle);

        Variant normalVariant = buildVariant(prefixSegments, damageStyle[0], suffixSegments, false);
        Variant criticalVariant = buildVariant(prefixSegments, damageStyle[0], suffixSegments, true);
        return new DamageTextTemplate(normalVariant, criticalVariant);
    }

    Component render(String damageText, boolean isCritical) {
        return isCritical ? critical.render(damageText) : normal.render(damageText);
    }

    private static void flatten(Component component, Style inherited,
                                List<Segment> prefixSegments, List<Segment> suffixSegments,
                                Style[] damageStyle) {
        Style effective = component.style().merge(inherited, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
        if (component instanceof TextComponent textComponent) {
            String content = textComponent.content();
            if (!content.isEmpty()) {
                if (damageStyle[0] == null) {
                    int idx = content.indexOf(SENTINEL);
                    if (idx >= 0) {
                        if (idx > 0) {
                            addSegment(prefixSegments, content.substring(0, idx), effective);
                        }
                        damageStyle[0] = effective;
                        int after = idx + SENTINEL.length();
                        if (after < content.length()) {
                            addSegment(suffixSegments, content.substring(after), effective);
                        }
                    } else {
                        addSegment(prefixSegments, content, effective);
                    }
                } else {
                    addSegment(suffixSegments, content.replace(SENTINEL, ""), effective);
                }
            }
        }
        for (Component child : component.children()) {
            flatten(child, effective, prefixSegments, suffixSegments, damageStyle);
        }
    }

    private static void addSegment(List<Segment> target, String text, Style style) {
        if (text.isEmpty()) return;
        if (!target.isEmpty()) {
            Segment last = target.get(target.size() - 1);
            if (last.style().equals(style)) {
                target.set(target.size() - 1, new Segment(last.text() + text, style));
                return;
            }
        }
        target.add(new Segment(text, style));
    }

    private static Variant buildVariant(List<Segment> rawPrefix, Style rawDamageStyle,
                                        List<Segment> rawSuffix, boolean makeBold) {
        List<Segment> prefix = adaptSegments(rawPrefix, makeBold);
        List<Segment> suffix = adaptSegments(rawSuffix, makeBold);
        if (rawDamageStyle == null) {
            Component combined = buildChain(prefix);
            return new Variant(false, combined == null ? Component.empty() : combined, null, null, Style.empty(), null);
        }
        Style dmgStyle = makeBold ? withBold(rawDamageStyle) : rawDamageStyle;
        if (suffix.isEmpty()) {
            if (prefix.isEmpty()) {
                return new Variant(true, null, "", null, dmgStyle, null);
            }
            if (prefix.size() == 1 && prefix.get(0).style().equals(dmgStyle)) {
                return new Variant(true, null, prefix.get(0).text(), null, dmgStyle, null);
            }
        }
        return new Variant(true, null, null, buildChain(prefix), dmgStyle, buildChain(suffix));
    }

    private static List<Segment> adaptSegments(List<Segment> raw, boolean makeBold) {
        if (!makeBold || raw.isEmpty()) return raw;
        List<Segment> adapted = new ArrayList<>(raw.size());
        for (Segment seg : raw) {
            addSegment(adapted, seg.text(), withBold(seg.style()));
        }
        return adapted;
    }

    private static Style withBold(Style style) {
        return style.merge(BOLD_STYLE, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
    }

    private static Component buildChain(List<Segment> segments) {
        if (segments.isEmpty()) return null;
        if (segments.size() == 1) {
            Segment seg = segments.get(0);
            return Component.text(seg.text(), seg.style());
        }
        TextComponent.Builder builder = Component.text();
        for (Segment seg : segments) {
            builder.append(Component.text(seg.text(), seg.style()));
        }
        return builder.build();
    }
}
