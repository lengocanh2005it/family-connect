package com.familyconnect.app.ui.common.components

import java.text.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Test

class AvatarInitialsTest {
    @Test fun firstLettersOfTheFirstTwoWordsMadeOfLettersOrDigits() {
        assertEquals("OA", avatarInitials("Owner A (demo)"))
        assertEquals("LV", avatarInitials("Lê Văn Bảo"))
        assertEquals("M2", avatarInitials("  mom   2nd "))
        assertEquals("B", avatarInitials("Bảo"))
    }

    @Test fun anAccentTypedAsACombiningMarkStaysInItsWord() {
        assertEquals("ĐA", avatarInitials(Normalizer.normalize("đức Anh", Normalizer.Form.NFD)))
    }

    @Test fun fallsBackToAnyLetterThenAQuestionMark() {
        assertEquals("D", avatarInitials("(dad)"))
        assertEquals("?", avatarInitials("  (!) "))
        assertEquals("?", avatarInitials(""))
    }
}
