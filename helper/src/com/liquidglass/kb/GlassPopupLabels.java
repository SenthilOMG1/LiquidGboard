package com.liquidglass.kb;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TextAppearanceSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.ImageView;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

final class GlassPopupLabels {
    private final IdentityHashMap<TextView, Choice> choices = new IdentityHashMap<>();
    private final IdentityHashMap<View, Icon> icons = new IdentityHashMap<>();
    private int pass;

    void reconcile(View root, int color, boolean picker) {
        pass++;
        if (color != 0) visit(root, color, picker);
        Iterator<Choice> iterator = choices.values().iterator();
        while (iterator.hasNext()) {
            Choice choice = iterator.next();
            if (choice.pass != pass) {
                choice.restore();
                iterator.remove();
            }
        }
        Iterator<Map.Entry<View, Icon>> images = icons.entrySet().iterator();
        while (images.hasNext()) {
            Map.Entry<View, Icon> image = images.next();
            if (image.getValue().pass == pass) continue;
            GlassLabels.paintUniversal(image.getKey(), 0);
            images.remove();
        }
    }

    private void visit(View view, int color, boolean picker) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            Choice choice = choices.get(text);
            if (choice == null) {
                choice = new Choice(text);
                choices.put(text, choice);
            }
            choice.pass = pass;
            if (picker) choice.reconcileGlyph(color);
            GlassLabels.paintUniversal(text, color);
        } else if (view instanceof ImageView) {
            Icon icon = icons.get(view);
            if (icon == null) {
                icon = new Icon();
                icons.put(view, icon);
            }
            icon.pass = pass;
            GlassLabels.paintUniversal(view, color);
        } else if (view instanceof ViewGroup && !view.getClass().getName().endsWith("CardView")) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) visit(group.getChildAt(i), color, picker);
        }
    }

    private static final class Icon { int pass; }

    private static final class Choice {
        final TextView view;
        int pass;
        CharSequence original, applied;
        int spanColor;
        float alpha = 1f;

        Choice(TextView view) {
            this.view = view;
        }

        void reconcileGlyph(int color) {
            if (view.getAlpha() > 0f && view.getAlpha() < 1f) {
                alpha = view.getAlpha();
                view.setAlpha(1f);
            }
            CharSequence current = view.getText();
            if (current == applied && spanColor == color) return;
            if (applied == null || current != applied) original = current;
            applied = null;
            if (!(original instanceof Spanned)) return;
            Spanned spans = (Spanned) original;
            ForegroundColorSpan[] foreground = spans.getSpans(0, spans.length(), ForegroundColorSpan.class);
            TextAppearanceSpan[] appearances = spans.getSpans(0, spans.length(), TextAppearanceSpan.class);
            if (foreground.length == 0 && appearances.length == 0) return;
            SpannableString styled = new SpannableString(original);
            for (ForegroundColorSpan span : foreground) styled.removeSpan(span);
            for (TextAppearanceSpan span : appearances) {
                styled.removeSpan(span);
                styled.setSpan(new TextAppearanceSpan(span.getFamily(), span.getTextStyle(), span.getTextSize(),
                        null, span.getLinkTextColor()), spans.getSpanStart(span), spans.getSpanEnd(span),
                        spans.getSpanFlags(span));
            }
            view.setText(styled);
            applied = view.getText();
            spanColor = color;
        }

        void restore() {
            if (applied != null && view.getText() == applied) view.setText(original);
            if (alpha != 1f && view.getAlpha() == 1f) view.setAlpha(alpha);
            GlassLabels.paintUniversal(view, 0);
        }
    }
}
