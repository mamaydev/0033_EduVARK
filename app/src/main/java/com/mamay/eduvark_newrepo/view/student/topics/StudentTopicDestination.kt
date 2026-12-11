package com.mamay.eduvark_newrepo.view.student.topics

/** Destination chosen when a student opens a topic card. */
enum class StudentTopicDestination {
    MATERIALS,
    CASE,
}

/**
 * Picks the most relevant screen for the active VARK and the topic content.
 *
 * Kinesthetic students go to the case screen when a case exists, to the
 * materials screen when only materials exist, and to the case screen when
 * neither exists because that screen renders both empty notices.
 */
internal fun resolveStudentTopicDestination(
    isKinesthetic: Boolean,
    materialAvailable: Boolean,
    caseAvailable: Boolean?,
): StudentTopicDestination = when {
    !isKinesthetic -> StudentTopicDestination.MATERIALS
    caseAvailable == true -> StudentTopicDestination.CASE
    materialAvailable -> StudentTopicDestination.MATERIALS
    else -> StudentTopicDestination.CASE
}
