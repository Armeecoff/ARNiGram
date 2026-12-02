package com.exteragram.messenger.arni;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class ARNiCustomizationActivity extends BaseFragment {

    private LinearLayout filterContainer;
    private LinearLayout inventoryContainer;
    private long currentUserId;

    private JSONArray cachedInventory = new JSONArray();
    private JSONObject cachedEquipped = new JSONObject();
    private String selectedFilter = "all";

    private static final String[] PROMO_TYPES = {
            "banner_photo",      // Фото-баннер профиля (URL)
            "banner_video",      // Видео-баннер профиля (URL MP4)
            "banner_gradient",   // Анимированный градиент шапки
            "name_gradient",     // Градиент ника (#HEX1,#HEX2,... или rainbow)
            "name_glow",         // Свечение ника (#HEX)
            "avatar_frame",      // Рамка аватарки (#HEX1,#HEX2|glow:#HEX)
            "custom_tag",        // Тег профиля (ТЕКСТ|#HEX)
            "custom_status",     // Статус вместо «В сети»
            "profile_particles", // Частицы (snow/stars/hearts/sakura/fire/rain/matrix/sparkles)
            "tap_particles",     // Взрыв частиц по тапу (hearts/stars/sparkles/fire/sakura)
            "msg_border",        // Рамка сообщений (#HEX или #HEX1,#HEX2)
            "badge_emoji",       // Премиум эмодзи (document_id)
            "badge_image",       // Картинка-значок (URL PNG/GIF)
            "theme"              // Тема (.attheme URL)
    };

    private static final String[] PROMO_TYPE_LABELS = {
            "Фото-баннер профиля (URL)",
            "Видео-баннер профиля (URL MP4)",
            "Анимированный градиент шапки (#HEX1,#HEX2)",
            "Градиент ника (#HEX1,#HEX2 или rainbow)",
            "Свечение ника (#HEX)",
            "Рамка аватарки (#HEX1,#HEX2|glow:#HEX)",
            "Тег профиля (ТЕКСТ|#HEX)",
            "Статус вместо «В сети» (до 40 символов)",
            "Частицы профиля (snow/stars/hearts/sakura/fire/rain/matrix/sparkles)",
            "Взрыв частиц по тапу (hearts/stars/sparkles/fire/sakura)",
            "Рамка сообщений (#HEX или #HEX1,#HEX2)",
            "Эмодзи-значок (Telegram ID)",
            "Картинка-значок (URL)",
            "Тема (.attheme URL)"
    };

    private static String getTypeDisplayName(String type) {
        if (type == null) return "Предмет";
        switch (type) {
            case "all":
                return "Все";
            case "banner_photo":
                return "Фото-баннер";
            case "banner_video":
                return "Видео-баннер";
            case "banner_gradient":
                return "Градиент шапки";
            case "name_gradient":
                return "Градиент ника";
            case "name_glow":
                return "Свечение ника";
            case "profile_particles":
                return "Частицы";
            case "tap_particles":
                return "Взрыв частиц";
            case "avatar_frame":
                return "Рамка аватара";
            case "custom_tag":
                return "Тег профиля";
            case "custom_status":
                return "Статус профиля";
            case "msg_border":
                return "Рамка сообщений";
            case "badge_emoji":
                return "Эмодзи-значок";
            case "badge_image":
                return "Картинка-значок";
            case "theme":
                return "Тема";
            default:
                return type;
        }
    }

    private static boolean isChatApplicable(String type) {
        return "name_gradient".equals(type)
                || "name_glow".equals(type)
                || "banner_photo".equals(type)
                || "banner_video".equals(type)
                || "banner_gradient".equals(type)
                || "profile_particles".equals(type);
    }

    private static boolean isBannerType(String type) {
        return "banner_photo".equals(type)
                || "banner_video".equals(type)
                || "banner_gradient".equals(type);
    }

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

        // --- БЛОК 2: МОЙ ИНВЕНТАРЬ + ФИЛЬТРЫ ---
        LinearLayout invCard = createCard(context);
        invCard.addView(createSectionTitle(context, "Мой инвентарь"));

        HorizontalScrollView filterScroll = new HorizontalScrollView(context);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterContainer = new LinearLayout(context);
        filterContainer.setOrientation(LinearLayout.HORIZONTAL);
        filterContainer.setPadding(0, 0, 0, AndroidUtilities.dp(8));
        filterScroll.addView(filterContainer);
        invCard.addView(filterScroll);

        inventoryContainer = new LinearLayout(context);
        inventoryContainer.setOrientation(LinearLayout.VERTICAL);
        invCard.addView(inventoryContainer);
        root.addView(invCard);

        // --- БЛОК 3: АДМИН-ПАНЕЛЬ (ТОЛЬКО ДЛЯ АДМИНА) ---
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

            EditText titleInput = createInput(context, "Название награды (например, Радужный ник)");
            adminCard.addView(titleInput);

            EditText valueInput = createInput(context, "Значение (URL / #HEX1,#HEX2 / rainbow / snow)");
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
        filterContainer.removeAllViews();
        inventoryContainer.removeAllViews();
        TextView loading = new TextView(context);
        loading.setText("Загрузка...");
        loading.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        inventoryContainer.addView(loading);

        ARNiManager.fetchMyInventory(currentUserId, (ok, data, error) -> {
            if (!ok || data == null) {
                inventoryContainer.removeAllViews();
                TextView errView = new TextView(context);
                errView.setText("Не удалось загрузить инвентарь");
                errView.setTextColor(Color.RED);
                inventoryContainer.addView(errView);
                return;
            }

            JSONObject user = data.optJSONObject("user");
            JSONObject source = user != null ? user : data;
            JSONArray inv = source.optJSONArray("inventory");
            JSONObject equipped = source.optJSONObject("equipped");

            cachedInventory = inv != null ? inv : new JSONArray();
            cachedEquipped = equipped != null ? equipped : new JSONObject();

            renderFilters(context);
            renderInventoryList(context);
        });
    }

    private void renderFilters(Context context) {
        filterContainer.removeAllViews();
        if (cachedInventory.length() == 0) return;

        Set<String> presentTypes = new LinkedHashSet<>();
        presentTypes.add("all");
        for (int i = 0; i < cachedInventory.length(); i++) {
            JSONObject item = cachedInventory.optJSONObject(i);
            if (item != null) {
                String t = item.optString("type", "");
                if (!t.isEmpty()) presentTypes.add(t);
            }
        }

        if (!presentTypes.contains(selectedFilter)) {
            selectedFilter = "all";
        }

        for (String type : presentTypes) {
            boolean active = type.equals(selectedFilter);
            TextView chip = new TextView(context);
            chip.setText(getTypeDisplayName(type));
            chip.setTextSize(13);
            chip.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            chip.setTextColor(active ? Color.WHITE : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            int ph = AndroidUtilities.dp(12);
            int pv = AndroidUtilities.dp(6);
            chip.setPadding(ph, pv, ph, pv);

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(active ? 0xFF7B61FF : Theme.getColor(Theme.key_windowBackgroundGray));
            bg.setCornerRadius(AndroidUtilities.dp(16));
            chip.setBackground(bg);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = AndroidUtilities.dp(6);
            chip.setLayoutParams(lp);

            chip.setOnClickListener(v -> {
                selectedFilter = type;
                renderFilters(context);
                renderInventoryList(context);
            });
            filterContainer.addView(chip);
        }
    }

    private void renderInventoryList(Context context) {
        inventoryContainer.removeAllViews();

        if (cachedInventory.length() == 0) {
            TextView empty = new TextView(context);
            empty.setText("Пока пусто. Добавьте косметику через бота или введите промокод выше!");
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            inventoryContainer.addView(empty);
            return;
        }

        int shownCount = 0;
        for (int i = 0; i < cachedInventory.length(); i++) {
            JSONObject item = cachedInventory.optJSONObject(i);
            if (item == null) continue;
            String type = item.optString("type");
            if (!"all".equals(selectedFilter) && !selectedFilter.equals(type)) {
                continue;
            }

            String title = item.optString("title");
            String value = item.optString("value");
            String itemId = item.optString("id", item.optString("code", ""));
            boolean isEquipped = value.equals(cachedEquipped.optString(type, ""));

            if (shownCount > 0) {
                View divider = new View(context);
                divider.setBackgroundColor(Theme.getColor(Theme.key_divider));
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1);
                dlp.topMargin = AndroidUtilities.dp(4);
                dlp.bottomMargin = AndroidUtilities.dp(4);
                inventoryContainer.addView(divider, dlp);
            }
            shownCount++;

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));

            LinearLayout textCol = new LinearLayout(context);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView titleView = new TextView(context);
            titleView.setText(title.isEmpty() ? getTypeDisplayName(type) : title);
            titleView.setTextSize(15);
            titleView.setTypeface(Typeface.DEFAULT_BOLD);
            titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            textCol.addView(titleView);

            TextView typeView = new TextView(context);
            typeView.setText(getTypeDisplayName(type) + (isEquipped ? " • Активно" : ""));
            typeView.setTextSize(12);
            typeView.setTextColor(isEquipped
                    ? 0xFF4CAF50
                    : Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            textCol.addView(typeView);

            row.addView(textCol);

            // Кнопка Надеть / Снять
            Button toggleBtn = createCompactButton(context, isEquipped ? "Снять" : "Надеть", isEquipped ? 0xFF607D8B : 0xFF4CAF50);
            toggleBtn.setOnClickListener(v -> {
                toggleBtn.setEnabled(false);
                boolean replacingBanner = !isEquipped && isBannerType(type) && (
                        !cachedEquipped.optString("banner_photo", "").isEmpty()
                                || !cachedEquipped.optString("banner_video", "").isEmpty()
                                || !cachedEquipped.optString("banner_gradient", "").isEmpty()
                );

                ARNiManager.equipItem(currentUserId, type, isEquipped ? null : value, title, (eqOk, eqData, eqErr) -> {
                    if (eqOk) {
                        if (replacingBanner) {
                            Toast.makeText(context, "Предыдущий баннер автоматически снят", Toast.LENGTH_SHORT).show();
                        }
                        loadInventory(context);
                    } else {
                        toggleBtn.setEnabled(true);
                        Toast.makeText(context, "Ошибка: " + eqErr, Toast.LENGTH_SHORT).show();
                    }
                });
            });
            row.addView(toggleBtn);

            // Кнопка "На чат" (каналы и группы)
            if (isChatApplicable(type)) {
                Button chatBtn = createCompactButton(context, "На чат", 0xFF9B51E0);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) chatBtn.getLayoutParams();
                lp.leftMargin = AndroidUtilities.dp(5);
                chatBtn.setOnClickListener(v -> showOwnedChatsDialog(context, type, value));
                row.addView(chatBtn);
            }

            // Кнопка удаления предмета
            if (!itemId.isEmpty()) {
                Button delBtn = createCompactButton(context, "🗑", 0xFFE53935);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) delBtn.getLayoutParams();
                lp.leftMargin = AndroidUtilities.dp(5);
                delBtn.setOnClickListener(v -> confirmDeleteItem(context, title.isEmpty() ? getTypeDisplayName(type) : title, itemId));
                row.addView(delBtn);
            }

            inventoryContainer.addView(row);
        }
    }

    private void confirmDeleteItem(Context context, String title, String itemId) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle("Удалить предмет?");
        builder.setMessage("Удалить «" + title + "» из инвентаря?");
        builder.setPositiveButton("Удалить", (d, w) -> {
            ARNiManager.deleteItem(currentUserId, itemId, (ok, data, err) -> {
                if (ok) {
                    Toast.makeText(context, "Предмет удалён", Toast.LENGTH_SHORT).show();
                    loadInventory(context);
                } else {
                    Toast.makeText(context, "Ошибка: " + err, Toast.LENGTH_SHORT).show();
                }
            });
        });
        builder.setNegativeButton("Отмена", null);
        showDialog(builder.create());
    }

    private void showOwnedChatsDialog(Context context, String type, String value) {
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
            String current = ARNiManager.getEquippedValue(-Math.abs(c.id), type);
            boolean isSet = value.equals(current);
            items[i] = (isSet ? "✓ " : "") + c.title + (isSet ? " (нажмите, чтобы снять)" : "");
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle("Выберите свой канал / группу");
        builder.setItems(items, (dialog, which) -> {
            TLRPC.Chat selected = ownedChats.get(which);
            String current = ARNiManager.getEquippedValue(-Math.abs(selected.id), type);
            boolean isSet = value.equals(current);
            ARNiManager.equipChatItem(currentUserId, selected.id, type, isSet ? null : value, (ok, data, err) -> {
                if (ok) {
                    Toast.makeText(context, isSet
                            ? getTypeDisplayName(type) + " снят с «" + selected.title + "»"
                            : getTypeDisplayName(type) + " установлен на «" + selected.title + "»", Toast.LENGTH_SHORT).show();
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
        tv.setTypeface(Typeface.DEFAULT_BOLD);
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

    private Button createCompactButton(Context context, String text, int color) {
        Button btn = new Button(context);
        btn.setText(text);
        btn.setTextSize(12);
        btn.setAllCaps(false);
        btn.setTextColor(Color.WHITE);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        int ph = AndroidUtilities.dp(10);
        int pv = AndroidUtilities.dp(6);
        btn.setPadding(ph, pv, ph, pv);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(AndroidUtilities.dp(8));
        btn.setBackground(bg);
        btn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return btn;
    }
}
