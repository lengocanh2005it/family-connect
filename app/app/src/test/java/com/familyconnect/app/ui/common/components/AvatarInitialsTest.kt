package com.familyconnect.app.ui.common.components

import java.text.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Test

class AvatarInitialsTest {
    @Test fun firstLettersOfTheFirstAndLastWordsMadeOfLettersOrDigits() {
        assertEquals("OA", avatarInitials("Owner A (demo)"))
        assertEquals("LB", avatarInitials("Lê Văn Bảo"))
        assertEquals("M2", avatarInitials("  mom   2nd "))
        assertEquals("NA", avatarInitials("Nguyễn Thị Ngọc Anh"))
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
