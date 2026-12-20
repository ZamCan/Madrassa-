package com.zamcan.madrassa.ui.components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.zamcan.madrassa.R;

/** Shared, accessible credential and form control. Label and errors never overlap input. */
public class FloatingOutlineField extends FrameLayout {
    private final EditText input;
    private final TextView label, errorText, prefix;
    private final ImageButton accessory;
    private final LinearLayout box;
    private final int border, accent, danger, ink, muted, surface;
    private String prefixCode = "";
    private boolean error, password, hidden = true;

    public FloatingOutlineField(Context context) { this(context, null); }
    public FloatingOutlineField(Context context, AttributeSet attrs) {
        super(context, attrs);
        setPadding(0, dp(4), 0, dp(12));
        border = context.getColor(R.color.edunoor_border);
        accent = context.getColor(R.color.edunoor_emerald_primary);
        danger = context.getColor(R.color.edunoor_clay);
        ink = context.getColor(R.color.edunoor_ink);
        muted = context.getColor(R.color.edunoor_muted);
        surface = context.getColor(R.color.edunoor_surface);
        LinearLayout stack = new LinearLayout(context);
        stack.setOrientation(LinearLayout.VERTICAL);
        addView(stack, new FrameLayout.LayoutParams(-1, -2));
        label = new TextView(context);
        label.setTextSize(13);
        label.setTextColor(ink);
        label.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        label.setPadding(dp(2), 0, dp(2), dp(8));
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        stack.addView(label, new LinearLayout.LayoutParams(-1, -2));
        box = new LinearLayout(context);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setMinimumHeight(dp(58));
        stack.addView(box, new LinearLayout.LayoutParams(-1, -2));
        prefix = new TextView(context);
        prefix.setTextSize(15);
        prefix.setTextColor(ink);
        prefix.setGravity(Gravity.CENTER);
        prefix.setMinHeight(dp(56));
        prefix.setMinWidth(dp(66));
        prefix.setPadding(dp(12), 0, dp(8), 0);
        prefix.setVisibility(GONE);
        box.addView(prefix, new LinearLayout.LayoutParams(-2, -2));
        input = new EditText(context);
        input.setId(View.generateViewId());
        input.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        input.setTextColor(ink);
        input.setHintTextColor(muted);
        input.setTextSize(16);
        input.setSingleLine(true);
        input.setMinHeight(dp(58));
        input.setPadding(dp(16), dp(14), dp(12), dp(14));
        input.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        box.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        accessory = new ImageButton(context);
        accessory.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        accessory.setPadding(dp(13), dp(13), dp(13), dp(13));
        accessory.setVisibility(GONE);
        box.addView(accessory, new LinearLayout.LayoutParams(dp(48), dp(48)));
        errorText = new TextView(context);
        errorText.setTextSize(12);
        errorText.setTextColor(danger);
        errorText.setPadding(dp(2), dp(6), dp(2), 0);
        errorText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        errorText.setVisibility(GONE);
        stack.addView(errorText, new LinearLayout.LayoutParams(-1, -2));
        input.setOnFocusChangeListener((v, focused) -> updateBorder());
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(Editable s) { if (error) clearError(); }
        });
        updateBorder();
    }
    public void setLabel(String text) {
        label.setText(text == null ? "" : text);
        label.setVisibility(text == null || text.isEmpty() ? GONE : VISIBLE);
        input.setContentDescription(text);
        label.setLabelFor(input.getId());
    }
    public void setExample(String example) { input.setHint(example == null ? "" : example); }
    public void setCountryPrefix(String code) {
        prefixCode = code == null ? "" : code.trim();
        prefix.setText(prefixCode);
        prefix.setVisibility(prefixCode.isEmpty() ? GONE : VISIBLE);
        prefix.setContentDescription(prefixCode);
        input.setPadding(dp(prefixCode.isEmpty() ? 16 : 4), dp(14), dp(12), dp(14));
    }
    public String getCountryPrefix() { return prefixCode; }
    public void setPrefixPicker(OnClickListener onPick) {
        prefix.setCompoundDrawablePadding(dp(4));
        Icon arrow = new Icon(true, false); arrow.setBounds(0, 0, dp(16), dp(16));
        prefix.setCompoundDrawablesRelative(null, null, arrow, null);
        prefix.setOnClickListener(v -> { if (onPick != null) onPick.onClick(this); });
    }
    public void setPickerMode(OnClickListener onPick) {
        input.setFocusable(false);
        input.setCursorVisible(false);
        OnClickListener action = v -> { if (onPick != null) onPick.onClick(this); };
        input.setOnClickListener(action);
        accessory.setImageDrawable(new Icon(true, false));
        accessory.setContentDescription(label.getText());
        accessory.setVisibility(VISIBLE);
        accessory.setOnClickListener(action);
    }
    public void setTypingMode() {
        input.setFocusableInTouchMode(true);
        input.setCursorVisible(true);
        input.setOnClickListener(null);
        accessory.setVisibility(password ? VISIBLE : GONE);
        if (password) configurePasswordToggle();
    }
    public void setValue(String value) { input.setText(value == null ? "" : value); clearError(); }
    public EditText getEditText() { return input; }
    public String getValue() {
        String typed = password ? input.getText().toString() : getTypedValue();
        return !prefixCode.isEmpty() && !typed.isEmpty() && !typed.startsWith("+")
                ? prefixCode + " " + typed : typed;
    }
    public String getTypedValue() { return password ? input.getText().toString() : input.getText().toString().trim(); }
    @Override public String toString() { return getValue(); }
    public void setPhoneMode() {
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        input.setAutofillHints(View.AUTOFILL_HINT_PHONE);
    }
    public void setPasswordMode() {
        password = true;
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setTypeface(android.graphics.Typeface.create("sans-serif", 0));
        input.setTransformationMethod(PasswordTransformationMethod.getInstance());
        input.setSaveEnabled(false);
        input.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        configurePasswordToggle();
    }
    private void configurePasswordToggle() {
        accessory.setVisibility(VISIBLE);
        accessory.setImageDrawable(new Icon(false, !hidden));
        accessory.setContentDescription(getContext().getString(hidden ? R.string.show_password : R.string.hide_password));
        accessory.setOnClickListener(v -> {
            int start = input.getSelectionStart(), end = input.getSelectionEnd();
            hidden = !hidden;
            input.setTransformationMethod(hidden ? PasswordTransformationMethod.getInstance() : null);
            if (start >= 0 && end >= 0) input.setSelection(Math.min(start, input.length()), Math.min(end, input.length()));
            configurePasswordToggle();
        });
    }
    public void setTextMode() { input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); }
    public void setNumberMode() { input.setInputType(InputType.TYPE_CLASS_NUMBER); }
    public void setEmailMode() {
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        input.setAutofillHints(View.AUTOFILL_HINT_EMAIL_ADDRESS);
    }
    public void setOnDoneAction(OnClickListener action) {
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((v, id, event) -> {
            if (id != EditorInfo.IME_ACTION_DONE || action == null) return false;
            action.onClick(this); return true;
        });
    }
    public void setErrorState(boolean value) { error = value; if (!value) errorText.setVisibility(GONE); updateBorder(); }
    public void setErrorMessage(CharSequence message) {
        error = true; errorText.setText(message); errorText.setVisibility(VISIBLE); updateBorder();
    }
    public void clearError() { setErrorState(false); }
    private void updateBorder() {
        boolean focused = input.hasFocus();
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(surface); shape.setCornerRadius(dp(12));
        shape.setStroke(dp(error || focused ? 2 : 1), error ? danger : focused ? accent : border);
        box.setBackground(shape);
        label.setTextColor(error ? danger : focused ? accent : ink);
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    /** Drawn geometry keeps icons consistent across Android fonts and locales. */
    private final class Icon extends Drawable {
        private final boolean arrow, slash;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(boolean arrow, boolean slash) { this.arrow = arrow; this.slash = slash; }
        public void draw(Canvas canvas) {
            canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(getBounds().width() / 24f, getBounds().height() / 24f);
            paint.setColor(muted); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
            Path path = new Path();
            if (arrow) { path.moveTo(6, 9); path.lineTo(12, 15); path.lineTo(18, 9); }
            else {
                path.moveTo(2, 12); path.cubicTo(7, 4, 17, 4, 22, 12);
                path.cubicTo(17, 20, 7, 20, 2, 12);
                canvas.drawCircle(12, 12, 3, paint);
                if (slash) { path.moveTo(3, 3); path.lineTo(21, 21); }
            }
            canvas.drawPath(path, paint); canvas.restore();
        }
        public void setAlpha(int a) { paint.setAlpha(a); }
        public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
