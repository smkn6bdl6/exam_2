package com.example

import com.example.data.ExamSecurityPolicy
import com.example.security.ExamSecurityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamSecurityPolicyTest {

    @Test
    fun hiddenLoginPortalAndDefaultProctorPinMatchPolicy() {
        assertEquals("https://lms.smkn6-bdl.sch.id", ExamSecurityPolicy.LOGIN_PORTAL_URL)
        assertEquals("Esemk4_6", ExamSecurityPolicy.DEFAULT_PROCTOR_PIN)
        assertEquals("10809707", ExamSecurityPolicy.DEFAULT_EXAM_EXIT_PASSWORD)
    }

    @Test
    fun allowsOfficialLmsLoginPortalsOverHttps() {
        assertTrue(ExamSecurityManager.isUrlAllowedForExam("https://lms.smkn6-bdl.sch.id"))
        assertTrue(ExamSecurityManager.isUrlAllowedForExam("https://lms.smkn6-bdl.sch.id/login/index.php"))
        assertTrue(ExamSecurityManager.isUrlAllowedForExam("https://lms.smkn6bdl.sch.id/mod/quiz/view.php?id=12"))
    }

    @Test
    fun blocksNonHttpsAndExternalUrls() {
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("http://lms.smkn6-bdl.sch.id"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("http://lms.smkn6bdl.sch.id"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("https://google.com"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("intent://scan/#Intent;end"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam(""))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam(null))
    }
}
