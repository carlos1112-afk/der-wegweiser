package de.wegweiser.app

import de.wegweiser.app.planning.CameraAction
import de.wegweiser.app.planning.MapCameraController
import de.wegweiser.app.planning.MapMode
import der.wegweiser.georouter.contracts.Coordinate
import kotlin.test.Test
import kotlin.test.assertEquals

class MapCameraControllerTest {
    private val route = listOf(Coordinate(52.52, 13.40), Coordinate(52.53, 13.41))
    private val rejoin = listOf(Coordinate(52.51, 13.39), Coordinate(52.53, 13.41))
    private val a = Coordinate(52.520, 13.400)
    private val b = Coordinate(52.521, 13.401)

    @Test
    fun showsRouteUntilFirstFixThenFollows() {
        val c = MapCameraController()
        assertEquals(CameraAction.FIT_ROUTE, c.next(MapMode.FOLLOW, route, null))
        assertEquals(CameraAction.START_FOLLOW, c.next(MapMode.FOLLOW, route, a))
        assertEquals(CameraAction.NONE, c.next(MapMode.FOLLOW, route, a))
        assertEquals(CameraAction.MOVE_ALONG, c.next(MapMode.FOLLOW, route, b))
    }

    @Test
    fun rejoinDoesNotInterruptFollowing() {
        val c = MapCameraController()
        c.next(MapMode.FOLLOW, route, a)
        assertEquals(CameraAction.NONE, c.next(MapMode.FOLLOW, rejoin, a))
        assertEquals(CameraAction.MOVE_ALONG, c.next(MapMode.FOLLOW, rejoin, b))
    }

    @Test
    fun draggedMapStaysPutUntilFollowIsResumed() {
        val c = MapCameraController()
        c.next(MapMode.FOLLOW, route, a)
        assertEquals(CameraAction.NONE, c.next(MapMode.FREE, route, a))
        assertEquals(CameraAction.NONE, c.next(MapMode.FREE, route, b))
        assertEquals(CameraAction.START_FOLLOW, c.next(MapMode.FOLLOW, route, b))
    }

    @Test
    fun overviewFitsOnceAndIgnoresFixes() {
        val c = MapCameraController()
        c.next(MapMode.FOLLOW, route, a)
        assertEquals(CameraAction.FIT_ROUTE, c.next(MapMode.OVERVIEW, route, a))
        assertEquals(CameraAction.NONE, c.next(MapMode.OVERVIEW, route, b))
        assertEquals(CameraAction.FIT_ROUTE, c.next(MapMode.OVERVIEW, rejoin, b))
    }

    @Test
    fun endOfRideLeavesMapWhereItIs() {
        val c = MapCameraController()
        c.next(MapMode.FOLLOW, rejoin, a)
        assertEquals(CameraAction.NONE, c.next(MapMode.FOLLOW, route, null))
    }
}
