package de.wegweiser.app

import android.Manifest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PermissionPolicyTest {
    private val fine = Manifest.permission.ACCESS_FINE_LOCATION
    private val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    private val notifications = Manifest.permission.POST_NOTIFICATIONS

    @Test
    fun notificationsAreOnlyRequestedFromAndroid13() {
        assertFalse(notifications in PermissionPolicy.navigation(26))
        assertFalse(notifications in PermissionPolicy.navigation(32))
        assertTrue(notifications in PermissionPolicy.navigation(33))
        assertTrue(listOf(fine, coarse).all { it in PermissionPolicy.navigation(35) })
    }

    @Test
    fun deniedNotificationsDoNotBlockNavigation() {
        assertTrue(PermissionPolicy.granted(mapOf(fine to true, coarse to true, notifications to false)))
    }

    @Test
    fun approximateLocationOnlyIsNotEnough() {
        assertFalse(PermissionPolicy.granted(mapOf(fine to false, coarse to true, notifications to true)))
    }

    @Test
    fun cancelledDialogIsNotGranted() {
        assertFalse(PermissionPolicy.granted(emptyMap()))
    }

    @Test
    fun deniedMicrophoneIsNotGranted() {
        assertFalse(PermissionPolicy.granted(mapOf(Manifest.permission.RECORD_AUDIO to false)))
    }
}
