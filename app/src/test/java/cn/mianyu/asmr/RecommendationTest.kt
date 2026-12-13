package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import org.junit.Assert.*
import org.junit.Test

class RecommendationTest {
    private fun title(id: String, topic: String, rating: Rating = Rating.ALL) =
        Work(id, "ASMR 测试作品 $id", "https://podcast.example.org/" + id, rating=rating, tags=listOf(topic,"ASMR","All Ages"),origin="test",labelVersion=ContentLabels.VERSION)
    private val popular = title("rj1","rain")
    private val second = title("rj2","Leaves")
    private val distant = title("rj3","Sea")
    private val listing = listOf(popular,second,distant)

    @Test fun coldStartKeepsSiteOrderAndExcludesBundledSuggestions() {
        val picks = Recommendations(emptyList(),emptyList(),false)
        assertEquals(listing,picks.rank(listing))
        assertEquals(listing,selectWorks(Feed.FOR_YOU,picks.rank(listing+soundscapes),false))
    }

    @Test fun relatedFavoritesMoveNewTopicsUpWithoutDuplicatingOrRepeatingRecentWork() {
        val likes = listOf(title("rj50"," SEA "))
        val profile = Recommendations(likes,listOf(Listening(popular)),false)
        assertEquals(listOf(distant,second,popular),profile.rank(listing))
        assertEquals(listing,Recommendations(listOf(title("rj58","all-ages")), emptyList(),false).rank(listing))
    }

    @Test fun restrictedHistoryCannotInfluenceLockedRecommendations() {
        val hidden=title("rj6","Sea",Rating.ADULT)
        val locked = Recommendations(listOf(hidden),listOf(Listening(popular.copy(rating=Rating.UNKNOWN))),false)
        assertEquals(listing,locked.rank(listOf(hidden)+listing))
        val open = Recommendations(listOf(hidden),emptyList(),true)
        assertEquals(distant,open.rank(listing).first())
    }

    @Test fun rotateSkipsDuplicatesAndKeepsAllWorksReachable() {
        val picks=Recommendations(listOf(second), listOf(Listening(popular)),true)
        val web = picks.rank(listing + distant)
        val a = selectWorks(Feed.FOR_YOU,web,true,0)
        val b = selectWorks(Feed.FOR_YOU,web,true,1)
        assertNotEquals(a.first(),b.first())
        assertEquals(3,b.size)
        assertEquals(listing.toSet(),b.toSet())
    }
}
