/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.OutlineTextContainerView;

/** El cuadro donde se escribe la contraseña de un respaldo: dos veces al crearlo y una al abrirlo. */
public final class BackupPasswordDialog {

    /** Prueba una contraseña. Al terminar llama a close, o a retry si no era la correcta y hay que pedirla otra vez. */
    public interface Attempt {
        void run(String password, Runnable close, Runnable retry);
    }

    private BackupPasswordDialog() {
    }

    /** Para un respaldo nuevo: la entrega cuando es bastante larga y las dos veces se escribió igual. */
    static void askNew(Activity activity, Theme.ResourcesProvider resourcesProvider, Utilities.Callback<String> onReady) {
        askNew(activity, resourcesProvider, R.string.TextGramBackupPasswordNewTitle, R.string.TextGramBackupPasswordNewText, R.string.TextGramBackupCreate, onReady);
    }

    public static void askNew(Activity activity, Theme.ResourcesProvider resourcesProvider, int title, int text, int button, Utilities.Callback<String> onReady) {
        final Field field = new Field(activity, getString(R.string.TextGramBackupPassword), resourcesProvider);
        final Field repeated = new Field(activity, getString(R.string.TextGramBackupPasswordRepeat), resourcesProvider);
        final AlertDialog dialog = create(activity, resourcesProvider, title, text, button, null, field, repeated);
        show(dialog, () -> {
            final String password = field.getPassword();
            if (password.length() < BackupCrypto.MIN_PASSWORD_LENGTH) {
                field.showError(formatString(R.string.TextGramBackupPasswordShort, BackupCrypto.MIN_PASSWORD_LENGTH));
            } else if (!password.equals(repeated.getPassword())) {
                repeated.showError(getString(R.string.TextGramBackupPasswordDifferent));
            } else {
                dialog.dismiss();
                onReady.run(password);
            }
        }, field, repeated);
    }

    /** Para abrir un respaldo: sigue en la pantalla hasta que se acierta o se cancela. */
    static void ask(Activity activity, Attempt attempt, Runnable onCancel) {
        ask(activity, R.string.TextGramBackupPasswordTitle, R.string.TextGramBackupPasswordText, null, attempt, onCancel);
    }

    /** @param onForgot lo que hace el botón «La olvidé»; null para no mostrarlo */
    public static void ask(Activity activity, int title, int text, Runnable onForgot, Attempt attempt, Runnable onCancel) {
        final Field field = new Field(activity, getString(R.string.TextGramBackupPassword), null);
        final AlertDialog dialog = create(activity, null, title, text, R.string.TextGramBackupPasswordButton, onForgot, field);
        dialog.setOnCancelListener(d -> onCancel.run());
        final boolean[] trying = new boolean[1];
        show(dialog, () -> {
            if (trying[0]) {
                return;
            }
            final String password = field.getPassword();
            if (password.isEmpty()) {
                field.showError(getString(R.string.TextGramBackupPassword));
                return;
            }
            trying[0] = true;
            final Browser.Progress progress = dialog.makeButtonLoading(AlertDialog.BUTTON_POSITIVE, false, true);
            progress.init();
            attempt.run(password, dialog::dismiss, () -> {
                trying[0] = false;
                progress.end();
                field.showError(getString(R.string.TextGramBackupPasswordWrong));
            });
        }, field);
    }

    private static AlertDialog create(Activity activity, Theme.ResourcesProvider resourcesProvider, int title, int text, int button, Runnable onForgot, Field... fields) {
        final LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        for (Field field : fields) {
            container.addView(field, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22, field == fields[0] ? 0 : 8, 22, 0));
        }
        fields[0].addEye(resourcesProvider, fields);
        final AlertDialog.Builder builder = new AlertDialog.Builder(activity, resourcesProvider)
            .setTitle(getString(title))
            .setMessage(getString(text))
            .setView(container)
            .setPositiveButton(getString(button), null)
            .setNegativeButton(getString(R.string.Cancel), (d, which) -> d.cancel());
        if (onForgot != null) {
            builder.setNeutralButton(getString(R.string.TextGramCloudForgot), (d, which) -> {
                d.dismiss();
                onForgot.run();
            });
        }
        final AlertDialog dialog = builder.create();
        dialog.setDismissDialogByButtons(false); // con un error se queda abierto, con lo que ya se escribió
        dialog.setCanceledOnTouchOutside(false);
        return dialog;
    }

    private static void show(AlertDialog dialog, Runnable submit, Field... fields) {
        for (int i = 0; i < fields.length; i++) {
            final Field next = i + 1 < fields.length ? fields[i + 1] : null;
            fields[i].editText.setImeOptions(next != null ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE);
            fields[i].editText.setOnEditorActionListener((view, action, event) -> {
                if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) {
                    return true; // un teclado físico avisa dos veces: al bajar la tecla y al soltarla
                }
                if (next != null) {
                    next.editText.requestFocus();
                } else {
                    submit.run();
                }
                return true;
            });
        }
        dialog.setPositiveButtonListener((d, which) -> submit.run());
        dialog.setOnShowListener(d -> {
            fields[0].editText.requestFocus();
            AndroidUtilities.showKeyboard(fields[0].editText);
        });
        dialog.setOnDismissListener(d -> AndroidUtilities.hideKeyboard(fields[0].editText));
        dialog.show();
    }

    /** Una contraseña en su recuadro. El nombre del recuadro se cambia por lo que falló. */
    private static final class Field extends OutlineTextContainerView {
        private final EditTextBoldCursor editText;
        private final LinearLayout row;
        private final String label;

        Field(Context context, String label, Theme.ResourcesProvider resourcesProvider) {
            super(context, resourcesProvider);
            this.label = label;
            setText(label);

            editText = new EditTextBoldCursor(context);
            editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            editText.setSingleLine(true);
            editText.setTransformationMethod(PasswordTransformationMethod.getInstance()); // va después: setSingleLine la quita
            editText.setTypeface(Typeface.DEFAULT);
            editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
            editText.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            editText.setPadding(dp(14), dp(14), dp(14), dp(14));
            editText.setBackground(null);
            editText.setCursorSize(dp(20));
            editText.setCursorWidth(1.5f);
            editText.setContentDescription(label);
            ThemeBind.textColor(editText, Theme.key_dialogTextBlack, resourcesProvider);
            ThemeBind.cursorColor(editText, Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider);
            attachEditText(editText);
            editText.setOnFocusChangeListener((view, focused) -> animateSelection(focused, focused || editText.length() > 0));
            editText.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    setText(label);
                    animateError(0);
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });

            row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(editText, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
            addView(row, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        /** El botón que deja ver lo escrito, en este recuadro y en los demás. */
        void addEye(Theme.ResourcesProvider resourcesProvider, Field... fields) {
            final ImageView eye = new ImageView(getContext());
            eye.setImageResource(R.drawable.msg_message);
            eye.setScaleType(ImageView.ScaleType.CENTER);
            eye.setContentDescription(getString(R.string.TwoStepVerificationShowPassword));
            ThemeBind.colorFilter(eye, Theme.key_windowBackgroundWhiteHintText, resourcesProvider, PorterDuff.Mode.SRC_IN);
            ThemeBind.selectorBackground(eye, Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider)), null, ThemeBind.of(Theme.key_listSelector), resourcesProvider);
            eye.setOnClickListener(view -> {
                final boolean show = editText.getTransformationMethod() != null;
                for (Field field : fields) {
                    final int start = field.editText.getSelectionStart(), end = field.editText.getSelectionEnd();
                    field.editText.setTransformationMethod(show ? null : PasswordTransformationMethod.getInstance());
                    field.editText.setSelection(start, end);
                }
                ThemeBind.colorFilter(eye, show ? Theme.key_windowBackgroundWhiteInputFieldActivated : Theme.key_windowBackgroundWhiteHintText, resourcesProvider, PorterDuff.Mode.SRC_IN);
            });
            row.addView(eye, LayoutHelper.createLinear(40, 40, 0, 0, 6, 0));
        }

        String getPassword() {
            return BackupCrypto.clean(editText.getText());
        }

        void showError(String text) {
            setText(text);
            animateError(1);
            AndroidUtilities.shakeViewSpring(this, 4);
            editText.requestFocus();
            editText.announceForAccessibility(text);
        }
    }
}
