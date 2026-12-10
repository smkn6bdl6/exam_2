package com.example

import com.example.data.ExamSecurityPolicy
import com.example.security.ExamSecurityManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamSecurityPolicyTest {

    @Test
    fun allowsOfficialLmsLoginPortalOverHttps() {
        assertTrue(ExamSecurityManager.isUrlAllowedForExam(ExamSecurityPolicy.LOGIN_PORTAL_URL))
        assertTrue(ExamSecurityManager.isUrlAllowedForExam("https://lms.smkn6bdl.sch.id/login/index.php"))
        assertTrue(ExamSecurityManager.isUrlAllowedForExam("https://lms.smkn6bdl.sch.id/mod/quiz/view.php?id=12"))
    }

    @Test
    fun blocksHiddenDashboardUrlAndNonHttpsSchemes() {
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("https://lms.smkn6-bdl.sch.id"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("https://lms.smkn6-bdl.sch.id/my/"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("http://lms.smkn6bdl.sch.id"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("https://google.com"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam("intent://scan/#Intent;end"))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam(""))
        assertFalse(ExamSecurityManager.isUrlAllowedForExam(null))
    }
}
