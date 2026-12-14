package com.aumakua.app.ui.login

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginPageInspectorTest {
    @Test fun visibleFormOrFrameIsNotBlank() {
        assertFalse(LoginPageInspector.Snapshot(500, 2, 0, 2).blank)
        // Text is not required: a mounted form is enough to keep the page usable.
        assertFalse(LoginPageInspector.Snapshot(0, 1, 0, 1).blank)
        // A security-check frame is a usable page too.
        assertFalse(LoginPageInspector.Snapshot(10, 0, 1, 0).blank)
    }

    @Test fun textOnlySecurityCheckIsNotBlank() {
        // Pinned by the on-device inspector suite: a text-only interstitial is
        // not an empty page, even with no controls at all.
        assertFalse(LoginPageInspector.Snapshot(57, 0, 0, 0).blank)
    }

    @Test fun zeroSizedFormOrEmptyShellIsBlank() {
        // Zero-height viewport case: the form exists in the DOM but every
        // container is laid out at 0px — text may remain, nobody can sign in.
        assertTrue(LoginPageInspector.Snapshot(300, 0, 0, 3).blank)
        // Empty shell: nothing mounted at all.
        assertTrue(LoginPageInspector.Snapshot(0, 0, 0, 0).blank)
    }
}
