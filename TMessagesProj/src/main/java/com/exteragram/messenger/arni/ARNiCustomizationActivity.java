package com.exteragram.messenger.arni;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.List;

public class ARNiCustomizationActivity extends BaseFragment {

    private LinearLayout inventoryContainer;
    private long currentUserId;

    private static final String[] PROMO_TYPES = {
            "badge_emoji",       // Премиум эмодзи (document_id)
            "badge_image",       // Картинка-значок (URL PNG/GIF)
            "banner_photo",      // Фото-баннер профиля (URL)
            "banner_video",      // Видео-баннер профиля (URL MP4)
            "theme",             // Тема (.attheme URL)
            "avatar_frame",      // Рамка аватарки (цвет или URL)
            "name_gradient",     // Градиент ника (#9B51E0,#FF007F)
            "custom_tag",        // Тег рядом с ником (VIP|#FF007F)
            "profile_particles"  // Частицы (snow/stars/hearts)
    };

    private static final String[] PROMO_TYPE_LABELS = {
            "Эмодзи-значок (Telegram ID)",
            "Картинка-значок (URL)",
            "Фото-баннер профиля (URL)",
            "Видео-баннер профиля (URL MP4)",
            "Уникальная тема (.attheme URL)",
            "Рамка аватарки (цвет/URL)",
            "Градиент ника (#HEX1,#HEX2)",
            "Кастомный тег (ТЕКСТ|#HEX)",
            "Частицы в профиле (snow/stars)"
    };

    @Override
    public View createView(Context context) {
        currentUserId = UserConfig.getInstance(currentAccount).getClientUserId();

        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("ARNiGram Кастомизация");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        ScrollView scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(16);
        root.setPadding(pad, pad, pad, pad);
        scrollView.addView(root);

        // --- БЛОК 1: ВВОД ПРОМОКОДА ---
        LinearLayout promoCard = createCard(context);
        promoCard.addView(createSectionTitle(context, "Активация промокода"));

        EditText promoInput = createInput(context, "Введите промокод (например, VIP2026)");
        promoCard.addView(promoInput);

        Button redeemBtn = createButton(context, "Активировать", 0xFF7B61FF);
        redeemBtn.setOnClickListener(v -> {
            String code = promoInput.getText().toString().trim();
            if (code.isEmpty()) {
                Toast.makeText(context, "Введите промокод", Toast.LENGTH_SHORT).show();
                return;
            }
            redeemBtn.setEnabled(false);
            ARNiManager.redeemPromo(currentUserId, code, (ok, data, error) -> {
                redeemBtn.setEnabled(true);
                if (ok) {
                    promoInput.setText("");
                    Toast.makeText(context, "Промокод активирован!", Toast.LENGTH_LONG).show();
                    loadInventory(context);
                } else {
                    Toast.makeText(context, "Ошибка: " + error, Toast.LENGTH_LONG).show();
                }
            });
        });
        promoCard.addView(redeemBtn);
        root.addView(promoCard);

        // --- БЛОК 2: МОЙ ИНВЕНТАРЬ ---
        LinearLayout invCard = createCard(context);
        invCard.addView(createSectionTitle(context, "Мой инвентарь"));
        inventoryContainer = new LinearLayout(context);
        inventoryContainer.setOrientation(LinearLayout.VERTICAL);
        invCard.addView(inventoryContainer);
        root.addView(invCard);

        // --- БЛОК 3: АДМИН-ПАНЕЛЬ (ТОЛЬКО ДЛЯ ТВОЕГО ID) ---
        if (ARNiManager.isAdmin(currentAccount)) {
            LinearLayout adminCard = createCard(context);
            adminCard.addView(createSectionTitle(context, "Админ-панель: Создать промокод"));

            EditText adminKeyInput = createInput(context, "ADMIN_KEY (сохраняется локально)");
            adminKeyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            adminKeyInput.setText(ARNiManager.getPrefs().getString("saved_admin_key", ""));
            adminCard.addView(adminKeyInput);

            EditText codeInput = createInput(context, "Код промокода (например, ARNI777)");
            adminCard.addView(codeInput);

            Spinner typeSpinner = new Spinner(context);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, PROMO_TYPE_LABELS);
            typeSpinner.setAdapter(adapter);
            adminCard.addView(typeSpinner);

            EditText titleInput = createInput(context, "Название награды (например, Неоновый ник)");
            adminCard.addView(titleInput);

            EditText valueInput = createInput(context, "Значение (ID эмодзи / URL фото, видео / #HEX)");
            adminCard.addView(valueInput);

            EditText limitInput = createInput(context, "Лимит активаций (0 = безлимит)");
            limitInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            limitInput.setText("0");
            adminCard.addView(limitInput);

            Button createBtn = createButton(context, "Создать промокод", 0xFFE91E63);
            createBtn.setOnClickListener(v -> {
                String aKey = adminKeyInput.getText().toString().trim();
                String code = codeInput.getText().toString().trim();
                String type = PROMO_TYPES[typeSpinner.getSelectedItemPosition()];
                String title = titleInput.getText().toString().trim();
                String value = valueInput.getText().toString().trim();
                int limit = 0;
                try {
                    limit = Integer.parseInt(limitInput.getText().toString().trim());
                } catch (Exception ignored) {}

                if (aKey.isEmpty() || code.isEmpty() || value.isEmpty()) {
                    Toast.makeText(context, "Заполните ключ, код и значение", Toast.LENGTH_SHORT).show();
                    return;
                }

                ARNiManager.getPrefs().edit().putString("saved_admin_key", aKey).apply();
                createBtn.setEnabled(false);

                ARNiManager.createPromo(aKey, code, type, title.isEmpty() ? code : title, value, limit, (ok, data, error) -> {
                    createBtn.setEnabled(true);
                    if (ok) {
                        codeInput.setText("");
                        titleInput.setText("");
                        valueInput.setText("");
                        Toast.makeText(context, "Промокод " + code.toUpperCase() + " создан!", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(context, "Ошибка: " + error, Toast.LENGTH_LONG).show();
                    }
                });
            });
            adminCard.addView(createBtn);
            root.addView(adminCard);
        }

        loadInventory(context);
        fragmentView = scrollView;
        return fragmentView;
    }

    private void loadInventory(Context context) {
        inventoryContainer.removeAllViews();
        TextView loading = new TextView(context);
        loading.setText("Загрузка...");
        loading.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        inventoryContainer.addView(loading);

        ARNiManager.fetchMyInventory(currentUserId, (ok, data, error) -> {
            inventoryContainer.removeAllViews();
            if (!ok || data == null) {
                TextView errView = new TextView(context);
                errView.setText("Не удалось загрузить инвентарь");
                errView.setTextColor(Color.RED);
                inventoryContainer.addView(errView);
                return;
            }

            JSONObject user = data.optJSONObject("user");
            JSONArray inv = user != null ? user.optJSONArray("inventory") : null;
            JSONObject equipped = user != null ? user.optJSONObject("equipped") : new JSONObject();

            if (inv == null || inv.length() == 0) {
                TextView empty = new TextView(context);
                empty.setText("Пока пусто. Введите промокод выше!");
                empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
                inventoryContainer.addView(empty);
                return;
            }

            for (int i = 0; i < inv.length(); i++) {
                JSONObject item = inv.optJSONObject(i);
                if (item == null) continue;
                String type = item.optString("type");
                String title = item.optString("title");
                String value = item.optString("value");
                boolean isEquipped = equipped != null && value.equals(equipped.optString(type, ""));

                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));

                TextView tv = new TextView(context);
                tv.setText(title + "\n(" + type + ")");
                tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tv);

                Button toggleBtn = createButton(context, isEquipped ? "Снять" : "Надеть", isEquipped ? 0xFF607D8B : 0xFF4CAF50);
                toggleBtn.setOnClickListener(v -> {
                    toggleBtn.setEnabled(false);
                    ARNiManager.equipItem(currentUserId, type, isEquipped ? null : value, title, (eqOk, eqData, eqErr) -> {
                        if (eqOk) {
                            loadInventory(context);
                        } else {
                            toggleBtn.setEnabled(true);
                            Toast.makeText(context, "Ошибка: " + eqErr, Toast.LENGTH_SHORT).show();
                        }
                    });
                });
                row.addView(toggleBtn);

                if ("name_gradient".equals(type)) {
                    Button chatBtn = createButton(context, "На канал", 0xFF9B51E0);
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) chatBtn.getLayoutParams();
                    lp.leftMargin = AndroidUtilities.dp(6);
                    chatBtn.setOnClickListener(v -> showOwnedChatsDialog(context, value));
                    row.addView(chatBtn);
                }

                inventoryContainer.addView(row);
            }
        });
    }

    private void showOwnedChatsDialog(Context context, String gradientValue) {
        MessagesController mc = MessagesController.getInstance(currentAccount);
        List<TLRPC.Chat> ownedChats = new ArrayList<>();

        for (TLRPC.Dialog dialog : mc.getAllDialogs()) {
            if (DialogObject.isChatDialog(dialog.id)) {
                TLRPC.Chat chat = mc.getChat(-dialog.id);
                if (chat != null && chat.creator) {
                    ownedChats.add(chat);
                }
            }
        }

        if (ownedChats.isEmpty()) {
            Toast.makeText(context, "У вас нет каналов или групп, где вы владелец", Toast.LENGTH_LONG).show();
            return;
        }

        CharSequence[] items = new CharSequence[ownedChats.size()];
        for (int i = 0; i < ownedChats.size(); i++) {
            TLRPC.Chat c = ownedChats.get(i);
            String current = ARNiManager.getEquippedValue(-Math.abs(c.id), "name_gradient");
            boolean isSet = gradientValue.equals(current);
            items[i] = (isSet ? "✓ " : "") + c.title + (isSet ? " (нажмите, чтобы снять)" : "");
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle("Выберите свой канал / группу");
        builder.setItems(items, (dialog, which) -> {
            TLRPC.Chat selected = ownedChats.get(which);
            String current = ARNiManager.getEquippedValue(-Math.abs(selected.id), "name_gradient");
            boolean isSet = gradientValue.equals(current);
            ARNiManager.equipChatGradient(currentUserId, selected.id, isSet ? null : gradientValue, (ok, data, err) -> {
                if (ok) {
                    Toast.makeText(context, isSet ? "Градиент снят с " + selected.title : "Градиент установлен на " + selected.title, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(context, "Ошибка: " + err, Toast.LENGTH_LONG).show();
                }
            });
        });
        showDialog(builder.create());
    }

    private LinearLayout createCard(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bg.setCornerRadius(AndroidUtilities.dp(12));
        card.setBackground(bg);
        int p = AndroidUtilities.dp(14);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = AndroidUtilities.dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView createSectionTitle(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        tv.setPadding(0, 0, 0, AndroidUtilities.dp(8));
        return tv;
    }

    private EditText createInput(Context context, String hint) {
        EditText et = new EditText(context);
        et.setHint(hint);
        et.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        et.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        et.setSingleLine(true);
        return et;
    }

    private Button createButton(Context context, String text, int color) {
        Button btn = new Button(context);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(AndroidUtilities.dp(8));
        btn.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = AndroidUtilities.dp(8);
        btn.setLayoutParams(lp);
        return btn;
    }
}
