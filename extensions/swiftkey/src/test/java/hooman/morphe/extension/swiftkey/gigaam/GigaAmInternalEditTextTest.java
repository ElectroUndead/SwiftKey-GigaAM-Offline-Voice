package hooman.morphe.extension.swiftkey.gigaam;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.app.Activity;
import android.content.Context;
import android.inputmethodservice.ExtractEditText;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class GigaAmInternalEditTextTest {

    static class KeyboardTextFieldEditText extends EditText {
        KeyboardTextFieldEditText(Context ctx) {
            super(ctx);
        }
    }

    @Test
    public void findsVisibleKeyboardTextFieldEditTextAndSkipsOverlayAndHidden() {
        Activity act = Robolectric.buildActivity(Activity.class).create().start().resume().visible().get();
        FrameLayout root = new FrameLayout(act);
        act.setContentView(root);

        EditText other = new EditText(act);
        root.addView(other, new FrameLayout.LayoutParams(300, 60));

        KeyboardTextFieldEditText hiddenTranslator = new KeyboardTextFieldEditText(act);
        hiddenTranslator.setVisibility(View.GONE);
        root.addView(hiddenTranslator, new FrameLayout.LayoutParams(300, 60));

        FrameLayout overlay = new FrameLayout(act);
        overlay.setTag("swiftkey_gigaam_voice_overlay");
        KeyboardTextFieldEditText overlayField = new KeyboardTextFieldEditText(act);
        overlay.addView(overlayField, new FrameLayout.LayoutParams(300, 60));
        root.addView(overlay, new FrameLayout.LayoutParams(400, 200));

        KeyboardTextFieldEditText activeTranslator = new KeyboardTextFieldEditText(act);
        root.addView(activeTranslator, new FrameLayout.LayoutParams(300, 60));

        root.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 400, 400);

        EditText found = GigaAmVoiceHook.findActiveInternalEditTextInTree(root);
        assertSame(activeTranslator, found);

        // When translator closes, hidden translator is skipped and overlay EditText is skipped
        activeTranslator.setVisibility(View.GONE);
        other.setVisibility(View.GONE);
        assertNull(GigaAmVoiceHook.findActiveInternalEditTextInTree(root));
    }

    @Test
    public void internalEditTextConnectionCommitsStreamingAndTriggersTextWatcher() {
        Activity act = Robolectric.buildActivity(Activity.class).create().start().resume().visible().get();
        KeyboardTextFieldEditText translatorField = new KeyboardTextFieldEditText(act);
        act.setContentView(translatorField);
        translatorField.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        translatorField.layout(0, 0, 400, 80);

        List<String> observed = new ArrayList<>();
        translatorField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                observed.add(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        InputConnection ic = GigaAmVoiceHook.createInternalEditTextConnection(translatorField);
        assertNotNull(ic);

        // Simulate streaming partial -> updated partial -> final commit
        ic.beginBatchEdit();
        ic.commitText("Привет", 1);
        ic.endBatchEdit();
        assertEquals("Привет", translatorField.getText().toString());

        ic.beginBatchEdit();
        CharSequence before = ic.getTextBeforeCursor(6, 0);
        assertEquals("Привет", before.toString());
        ic.deleteSurroundingText(6, 0);
        ic.commitText("Привет, как дела ", 1);
        ic.endBatchEdit();

        assertEquals("Привет, как дела ", translatorField.getText().toString());
        assertEquals("Привет, как дела ", observed.get(observed.size() - 1));
    }

    @Test
    public void skipsAndroidFullscreenExtractEditTextInLandscape() {
        Activity act = Robolectric.buildActivity(Activity.class).create().start().resume().visible().get();
        FrameLayout decor = new FrameLayout(act);
        act.setContentView(decor);

        FrameLayout extractArea = new FrameLayout(act);
        extractArea.setId(android.R.id.extractArea);
        ExtractEditText extractEt = new ExtractEditText(act);
        extractEt.setId(android.R.id.inputExtractEditText);
        extractArea.addView(extractEt, new FrameLayout.LayoutParams(400, 100));
        decor.addView(extractArea, new FrameLayout.LayoutParams(400, 120));

        // Even an ExtractEditText outside extractArea must be skipped
        ExtractEditText looseExtract = new ExtractEditText(act);
        decor.addView(looseExtract, new FrameLayout.LayoutParams(400, 80));

        decor.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 400, 400);

        assertNull(GigaAmVoiceHook.findActiveInternalEditTextInTree(decor));

        // Meanwhile an actual internal Translator editor inside inputArea is still found
        FrameLayout inputArea = new FrameLayout(act);
        inputArea.setId(android.R.id.inputArea);
        KeyboardTextFieldEditText translator = new KeyboardTextFieldEditText(act);
        inputArea.addView(translator, new FrameLayout.LayoutParams(300, 60));
        decor.addView(inputArea, new FrameLayout.LayoutParams(400, 200));
        decor.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 400, 400);

        assertSame(translator, GigaAmVoiceHook.findActiveInternalEditTextInTree(decor));
    }

    static class LottieVoiceMicrophoneView extends View {
        LottieVoiceMicrophoneView(Context ctx) {
            super(ctx);
        }
    }

    @Test
    public void disablesStockAiVoiceAndRecognizesLottieMicView() {
        Activity act = Robolectric.buildActivity(Activity.class).create().start().resume().visible().get();
        GigaAmVoiceHook.resetStockWhisperAssetCacheForTests();
        // Default/custom engine or stripped ggml-small-q4_1.bin must disable stock Microsoft AI Voice
        org.junit.Assert.assertTrue(GigaAmVoiceHook.shouldDisableStockAiVoiceForContext(act));
        org.junit.Assert.assertTrue(GigaAmVoiceHook.shouldDisableStockAiVoiceForContext(null));

        // LottieVoiceMicrophoneView is recognized even without a contentDescription
        LottieVoiceMicrophoneView lottieMic = new LottieVoiceMicrophoneView(act);
        org.junit.Assert.assertTrue(GigaAmVoiceHook.isVoiceMicView(lottieMic));

        View plain = new View(act);
        org.junit.Assert.assertFalse(GigaAmVoiceHook.isVoiceMicView(plain));
        plain.setContentDescription("Голосовой ввод с ИИ");
        org.junit.Assert.assertTrue(GigaAmVoiceHook.isVoiceMicView(plain));
    }
}
