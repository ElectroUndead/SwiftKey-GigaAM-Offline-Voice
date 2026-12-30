package app.morphe.extension.swiftkey.mods;

import android.app.Activity;
import android.inputmethodservice.InputMethodService;
import android.view.KeyEvent;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.View;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class WebViewAuthImeGuardTest {

    @After
    public void tearDown() {
        WebViewAuthImeGuard.resetForTests();
    }

    private static final class CountingInputConnection extends BaseInputConnection {
        final AtomicInteger blockingReads = new AtomicInteger();
        final AtomicInteger writes = new AtomicInteger();

        CountingInputConnection(View view) {
            super(view, false);
        }

        @Override public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
            blockingReads.incrementAndGet();
            return new ExtractedText();
        }

        @Override public CharSequence getTextBeforeCursor(int n, int flags) {
            blockingReads.incrementAndGet();
            return "secret";
        }

        @Override public CharSequence getTextAfterCursor(int n, int flags) {
            blockingReads.incrementAndGet();
            return "after";
        }

        @Override public CharSequence getSelectedText(int flags) {
            blockingReads.incrementAndGet();
            return "sel";
        }

        @Override public int getCursorCapsMode(int reqModes) {
            blockingReads.incrementAndGet();
            return 1;
        }

        @Override public boolean commitText(CharSequence text, int newCursorPosition) {
            writes.incrementAndGet();
            return true;
        }

        @Override public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            writes.incrementAndGet();
            return true;
        }

        @Override public boolean sendKeyEvent(KeyEvent event) {
            writes.incrementAndGet();
            return true;
        }
    }

    private static final class FakeIme extends InputMethodService {
        String pkg = "com.touchtype.swiftkey.beta.modded";
        EditorInfo editorInfo;

        @Override public String getPackageName() {
            return pkg;
        }

        @Override public EditorInfo getCurrentInputEditorInfo() {
            return editorInfo;
        }
    }

    @Test
    public void passesThroughWhenAuthActivityIsNotActiveOrDifferentPackage() {
        FakeIme ime = new FakeIme();
        ime.editorInfo = new EditorInfo();
        ime.editorInfo.packageName = ime.pkg;
        CountingInputConnection raw = new CountingInputConnection(new View(RuntimeEnvironment.getApplication()));

        // Not active yet -> returns raw untouched
        assertSame(raw, WebViewAuthImeGuard.wrapIfNeeded(ime, raw));

        // Active, but focused app is another package -> returns raw untouched
        Activity act = Robolectric.buildActivity(Activity.class).create().get();
        WebViewAuthImeGuard.markResumed(act);
        ime.editorInfo.packageName = "org.telegram.messenger";
        assertSame(raw, WebViewAuthImeGuard.wrapIfNeeded(ime, raw));
    }

    @Test
    public void blocksSynchronousReadsButAllowsTypingDuringInProcessWebViewAuth() {
        FakeIme ime = new FakeIme();
        ime.editorInfo = new EditorInfo();
        ime.editorInfo.packageName = ime.pkg;
        CountingInputConnection raw = new CountingInputConnection(new View(RuntimeEnvironment.getApplication()));
        Activity act = Robolectric.buildActivity(Activity.class).create().get();

        WebViewAuthImeGuard.markResumed(act);
        InputConnection guarded = WebViewAuthImeGuard.wrapIfNeeded(ime, raw);
        assertNotSame(raw, guarded);
        // Cached for same raw IC
        assertSame(guarded, WebViewAuthImeGuard.wrapIfNeeded(ime, raw));

        // Synchronous reads short-circuit with 0 calls to raw IC
        assertNull(guarded.getExtractedText(new ExtractedTextRequest(), 0));
        assertEquals("", guarded.getTextBeforeCursor(10, 0));
        assertEquals("", guarded.getTextAfterCursor(10, 0));
        assertNull(guarded.getSelectedText(0));
        assertNull(guarded.getSurroundingText(10, 10, 0));
        assertEquals(0, guarded.getCursorCapsMode(0));
        assertEquals(0, raw.blockingReads.get());

        // Async writes pass straight through
        assertTrue(guarded.commitText("a", 1));
        assertTrue(guarded.deleteSurroundingText(1, 0));
        assertTrue(guarded.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A)));
        assertEquals(3, raw.writes.get());

        // Once auth activity pauses/closes, raw IC is returned untouched again
        WebViewAuthImeGuard.markInactive(act);
        assertSame(raw, WebViewAuthImeGuard.wrapIfNeeded(ime, raw));
    }
}
