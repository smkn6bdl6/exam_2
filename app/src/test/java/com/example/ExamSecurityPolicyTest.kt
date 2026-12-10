package com.example

import com.example.data.ExamSecurityPolicy
import com.example.security.ExamSecurityManager
import com.example.security.LocationSample
import com.example.security.SchoolGeofenceManager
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
        assertEquals(-5.472111, ExamSecurityPolicy.SCHOOL_LATITUDE, 0.000001)
        assertEquals(105.245624, ExamSecurityPolicy.SCHOOL_LONGITUDE, 0.000001)
        assertEquals(500.0, ExamSecurityPolicy.SCHOOL_GEOFENCE_RADIUS_METERS, 0.01)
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

    @Test
    fun geofenceDistanceMatchesSchoolRadiusBoundaries() {
        val centerDistance = SchoolGeofenceManager.calculateDistanceMeters(
            lat1 = ExamSecurityPolicy.SCHOOL_LATITUDE,
            lon1 = ExamSecurityPolicy.SCHOOL_LONGITUDE,
            lat2 = ExamSecurityPolicy.SCHOOL_LATITUDE,
            lon2 = ExamSecurityPolicy.SCHOOL_LONGITUDE,
        )
        assertTrue(centerDistance < 1.0)

        // ~222m north of SMKN 6 Bandar Lampung
        val insideDistance = SchoolGeofenceManager.calculateDistanceMeters(
            lat1 = -5.470111,
            lon1 = 105.245624,
            lat2 = ExamSecurityPolicy.SCHOOL_LATITUDE,
            lon2 = ExamSecurityPolicy.SCHOOL_LONGITUDE,
        )
        assertTrue("Expected inside 500m, was $insideDistance", insideDistance <= 500.0)

        // ~1.1km south of SMKN 6 Bandar Lampung
        val outsideDistance = SchoolGeofenceManager.calculateDistanceMeters(
            lat1 = -5.482111,
            lon1 = 105.245624,
            lat2 = ExamSecurityPolicy.SCHOOL_LATITUDE,
            lon2 = ExamSecurityPolicy.SCHOOL_LONGITUDE,
        )
        assertTrue("Expected outside 500m, was $outsideDistance", outsideDistance > 500.0)
    }

    @Test
    fun detectsFakeGpsProviderDiscrepancyAndTeleportation() {
        val schoolGps = LocationSample(
            latitude = -5.472111,
            longitude = 105.245624,
            accuracyMeters = 10f,
            timeMs = 1_700_000_000_000L,
            isMock = false,
        )
        val nearbyNetwork = LocationSample(
            latitude = -5.472900,
            longitude = 105.246200,
            accuracyMeters = 120f,
            timeMs = 1_700_000_005_000L,
            isMock = false,
        )
        val farSpoofedNetwork = LocationSample(
            latitude = -5.390000, // ~9km away in Bandar Lampung
            longitude = 105.260000,
            accuracyMeters = 100f,
            timeMs = 1_700_000_005_000L,
            isMock = false,
        )

        assertFalse(SchoolGeofenceManager.hasProviderDiscrepancy(schoolGps, nearbyNetwork))
        assertTrue(SchoolGeofenceManager.hasProviderDiscrepancy(schoolGps, farSpoofedNetwork))

        val normalWalk = LocationSample(
            latitude = -5.472500,
            longitude = 105.245800,
            accuracyMeters = 15f,
            timeMs = 1_700_000_010_000L,
            isMock = false,
        )
        val teleportJump = LocationSample(
            latitude = -5.410000, // ~7km jump in 5s
            longitude = 105.245624,
            accuracyMeters = 15f,
            timeMs = 1_700_000_005_000L,
            isMock = false,
        )

        assertFalse(SchoolGeofenceManager.isTeleportationAnomaly(schoolGps, normalWalk))
        assertTrue(SchoolGeofenceManager.isTeleportationAnomaly(schoolGps, teleportJump))
    }
}


