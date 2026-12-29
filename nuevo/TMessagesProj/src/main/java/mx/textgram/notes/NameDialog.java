/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.OutlineTextContainerView;

/** Un cuadro que pide un nombre. Si se deja vacío no se cierra. */
final class NameDialog {

    private NameDialog() {
    }

    /**
     * @param name  el que ya tiene, o vacío
     * @param below lo que va debajo del campo; null si nada
     */
    static void show(BaseFragment fragment, String title, String hint, String name, int maxLength, String button, View below, Utilities.Callback<String> onDone) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        final LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);

        final OutlineTextContainerView box = new OutlineTextContainerView(activity, resourcesProvider);
        box.setText(hint);
        final EditTextBoldCursor field = new EditTextBoldCursor(activity);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        field.setPadding(dp(14), dp(14), dp(14), dp(14));
        field.setBackground(null);
        field.setCursorSize(dp(20));
        field.setCursorWidth(1.5f);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setContentDescription(hint);
        ThemeBind.textColor(field, Theme.key_dialogTextBlack, resourcesProvider);
        ThemeBind.cursorColor(field, Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider);
        box.attachEditText(field);
        field.setOnFocusChangeListener((view, focused) -> box.animateSelection(focused, focused || field.length() > 0));
        box.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        layout.addView(box, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22, 4, 22, 0));
        field.setText(name);
        field.setSelection(field.length());
        if (below != null) {
            layout.addView(below, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 12, 16, 4));
        }

        final AlertDialog dialog = new AlertDialog.Builder(activity, resourcesProvider)
            .setTitle(title)
            .setView(layout)
            .setPositiveButton(button, null)
            .setNegativeButton(getString(R.string.Cancel), (d, which) -> d.dismiss())
            .create();
        dialog.setDismissDialogByButtons(false);
        final Runnable save = () -> {
            final String text = field.getText().toString().trim();
            if (text.isEmpty()) {
                AndroidUtilities.shakeViewSpring(box, 4);
                return;
            }
            dialog.dismiss();
            onDone.run(text);
        };
        field.setOnEditorActionListener((view, action, event) -> {
            save.run();
            return true;
        });
        dialog.setPositiveButtonListener((d, which) -> save.run());
        dialog.setOnShowListener(d -> {
            field.requestFocus();
            AndroidUtilities.showKeyboard(field);
        });
        fragment.showDialog(dialog, d -> AndroidUtilities.hideKeyboard(field));
    }
}
