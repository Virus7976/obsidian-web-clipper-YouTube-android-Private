package app.marginalia

import app.marginalia.ui.TabPlaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Each home tab keeps its place in the list, through the app being put away and brought back. */
class TabPlacesTest {
    @Test fun placesSurviveSavingAndReading() {
        val p = TabPlaces()
        p["library"] = 12 to 340
        p["feed"] = 3 to 0
        val back = TabPlaces.decode(p.encode())
        assertEquals(12 to 340, back["library"])
        assertEquals(3 to 0, back["feed"])
        assertNull("a tab never scrolled has no place", back["queue"])
    }

    @Test fun aNewPlaceReplacesTheOld() {
        val p = TabPlaces()
        p["library"] = 12 to 340
        p["library"] = 0 to 0
        assertEquals(0 to 0, TabPlaces.decode(p.encode())["library"])
    }

    @Test fun brokenTextGivesNoPlacesInsteadOfACrash() {
        val back = TabPlaces.decode("library=x,1;=2,3;feed=4;queue=-1,0;;playlists=5,6")
        assertNull(back["library"])
        assertNull(back["feed"])
        assertNull(back["queue"])
        assertEquals(5 to 6, back["playlists"])
        assertNull(TabPlaces.decode("")["library"])
    }
}
