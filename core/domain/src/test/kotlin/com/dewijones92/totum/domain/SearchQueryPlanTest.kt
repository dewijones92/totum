package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryPlanTest {

    @Test
    fun `plain query passes through unchanged`() {
        val plan = FuzzyMatch.query("  amber flux 2024  ").remotePlan()

        assertEquals(SearchQueryPlan.PassThrough("amber flux 2024"), plan)
    }

    @Test
    fun `shared base with OR, exclusion and size plans one clean remote query`() {
        val plan = FuzzyMatch.query("amber flux 2024 hevc OR 265 -cam <5gb").remotePlan()

        assertTrue(plan is SearchQueryPlan.Planned)
        val planned = plan as SearchQueryPlan.Planned
        assertEquals(listOf("amber flux 2024"), planned.remoteQueries)
        assertTrue(planned.filter.hasOperators)
    }

    @Test
    fun `pure top-level OR expands each branch`() {
        val plan = FuzzyMatch.query(""""amber flux" OR "slow otters"""").remotePlan() as SearchQueryPlan.Planned

        assertEquals(listOf("amber flux", "slow otters"), plan.remoteQueries)
        assertEquals(2, plan.totalBranches)
    }

    @Test
    fun `grouped OR with exclusion expands branches and keeps exclusion local`() {
        val plan = FuzzyMatch.query("(red boat OR blue train) -cam").remotePlan() as SearchQueryPlan.Planned

        assertEquals(listOf("red boat", "blue train"), plan.remoteQueries)
        assertTrue(FuzzyMatch.matches(plan.filter, FuzzyMatch.text(listOf("Red Boat 2024"))))
        assertFalse(FuzzyMatch.matches(plan.filter, FuzzyMatch.text(listOf("Red Boat 2024 CAM"))))
    }

    @Test
    fun `OR branches distribute a non-distinctive year base`() {
        val plan = FuzzyMatch.query("""("amber flux" OR "slow otters") 2024""").remotePlan() as SearchQueryPlan.Planned

        assertEquals(listOf("amber flux 2024", "slow otters 2024"), plan.remoteQueries)
    }

    @Test
    fun `pure OR is capped at three remote branches by default`() {
        val plan = FuzzyMatch.query("alston OR bobbins OR lumo OR skrel").remotePlan() as SearchQueryPlan.Planned

        assertEquals(listOf("alston", "bobbins", "lumo"), plan.remoteQueries)
        assertEquals(4, plan.totalBranches)
    }

    @Test
    fun `exclusion-only and size-only queries send no remote request`() {
        val excluded = FuzzyMatch.query("-cam").remotePlan() as SearchQueryPlan.Planned
        val sized = FuzzyMatch.query("<5gb").remotePlan() as SearchQueryPlan.Planned

        assertEquals(emptyList<String>(), excluded.remoteQueries)
        assertEquals(emptyList<String>(), sized.remoteQueries)
    }

    @Test
    fun `phrase and exclusion with base send one clean query`() {
        val plan = FuzzyMatch.query(""""amber flux" -cam""").remotePlan() as SearchQueryPlan.Planned

        assertEquals(listOf("amber flux"), plan.remoteQueries)
    }
}
