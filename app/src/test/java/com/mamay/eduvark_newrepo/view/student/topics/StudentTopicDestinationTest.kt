package com.mamay.eduvark_newrepo.view.student.topics

import org.junit.Assert.assertEquals
import org.junit.Test

class StudentTopicDestinationTest {

    @Test
    fun nonKinestheticWithMaterialsOpensMaterials() {
        assertEquals(
            StudentTopicDestination.MATERIALS,
            resolveStudentTopicDestination(
                isKinesthetic = false,
                materialAvailable = true,
                caseAvailable = null,
            ),
        )
    }

    @Test
    fun nonKinestheticWithoutMaterialsOpensMaterialsEmptyState() {
        assertEquals(
            StudentTopicDestination.MATERIALS,
            resolveStudentTopicDestination(
                isKinesthetic = false,
                materialAvailable = false,
                caseAvailable = null,
            ),
        )
    }

    @Test
    fun kinestheticWithCaseOpensCaseEvenWhenMaterialsExist() {
        assertEquals(
            StudentTopicDestination.CASE,
            resolveStudentTopicDestination(
                isKinesthetic = true,
                materialAvailable = true,
                caseAvailable = true,
            ),
        )
    }

    @Test
    fun kinestheticWithoutCaseWithMaterialsOpensMaterials() {
        assertEquals(
            StudentTopicDestination.MATERIALS,
            resolveStudentTopicDestination(
                isKinesthetic = true,
                materialAvailable = true,
                caseAvailable = false,
            ),
        )
    }

    @Test
    fun kinestheticWithoutCaseOrMaterialsOpensCaseForBothNotices() {
        assertEquals(
            StudentTopicDestination.CASE,
            resolveStudentTopicDestination(
                isKinesthetic = true,
                materialAvailable = false,
                caseAvailable = false,
            ),
        )
    }

    @Test
    fun kinestheticWithNullCaseAndMaterialsOpensMaterials() {
        assertEquals(
            StudentTopicDestination.MATERIALS,
            resolveStudentTopicDestination(
                isKinesthetic = true,
                materialAvailable = true,
                caseAvailable = null,
            ),
        )
    }

    @Test
    fun kinestheticWithNullCaseWithoutMaterialsOpensCase() {
        assertEquals(
            StudentTopicDestination.CASE,
            resolveStudentTopicDestination(
                isKinesthetic = true,
                materialAvailable = false,
                caseAvailable = null,
            ),
        )
    }
}
