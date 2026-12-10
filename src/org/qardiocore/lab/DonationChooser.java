package org.qardiocore.lab;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

/** Optional external PayPal.Me link. A selection alone never opens the browser. */
final class DonationChooser {
    interface OpenLink { void open(String url); }

    static String link(int amount, String currency) {
        if (amount != 5 && amount != 10 && amount != 15)
            throw new IllegalArgumentException("Unsupported donation amount");
        if (!"EUR".equals(currency) && !"USD".equals(currency))
            throw new IllegalArgumentException("Unsupported donation currency");
        return ProjectLinks.PAYPAL + "/" + amount + currency;
    }

    static void show(Context context, OpenLink browser) {
        ScrollView scroll = new ScrollView(context);
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding = DesignTokens.dp(context, 20);
        panel.setPadding(padding, 0, padding, 0);
        scroll.addView(panel);

        RadioGroup currencies = group(context, panel, "Currency");
        RadioButton eur = choice(currencies, "EUR");
        RadioButton usd = choice(currencies, "USD");
        RadioGroup amounts = group(context, panel, "Choose an amount");
        RadioButton[] buttons = new RadioButton[3];
        int[] values = {5, 10, 15};
        for (int i = 0; i < values.length; i++) {
            buttons[i] = choice(amounts, Integer.toString(values[i]));
            buttons[i].setTag(values[i]);
        }
        currencies.setOnCheckedChangeListener((group, id) -> {
            String symbol = id == usd.getId() ? "$" : "€";
            for (int i = 0; i < values.length; i++) buttons[i].setText(symbol + values[i]);
        });
        String country = context.getResources().getConfiguration().locale.getCountry();
        currencies.check("US".equals(country) ? usd.getId() : eur.getId());
        AlertDialog dialog = new AlertDialog.Builder(context)
            .setTitle("Support development")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue to PayPal", (d, which) -> {
                RadioButton amount = amounts.findViewById(amounts.getCheckedRadioButtonId());
                if (amount != null)
                    browser.open(link((Integer) amount.getTag(), usd.isChecked() ? "USD" : "EUR"));
            }).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        amounts.setOnCheckedChangeListener((group, id) ->
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(id != View.NO_ID));
    }

    private static RadioGroup group(Context context, LinearLayout panel, String title) {
        TextView label = new TextView(context);
        label.setText(title);
        panel.addView(label);
        RadioGroup result = new RadioGroup(context);
        result.setOrientation(LinearLayout.HORIZONTAL);
        panel.addView(result);
        return result;
    }

    private static RadioButton choice(RadioGroup group, String text) {
        RadioButton button = new RadioButton(group.getContext());
        button.setId(View.generateViewId());
        button.setText(text);
        button.setMinHeight(DesignTokens.dp(group.getContext(), 48));
        group.addView(button, new RadioGroup.LayoutParams(0, -2, 1f));
        return button;
    }

    private DonationChooser() {}
}
