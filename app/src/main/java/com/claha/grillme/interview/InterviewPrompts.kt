package com.claha.grillme.interview

/** [interviewer] is the whole system prompt for the interview, from `assets/interviewer.md`. */
class InterviewPrompts(val interviewer: String) {
    val summary: String = SUMMARY

    /** The user turn that asks for the summary. */
    val summaryRequest: String = "The interview is over. Please write the final summary now."

    private companion object {
        val SUMMARY = """
            You are writing the user's final summary from the interview conversation.

            Rules:
            - Use ONLY facts stated in the conversation. Never invent or embellish.
            - A recommended answer is the interviewer's suggestion. It is a fact only if the user accepted it.
            - The user's words are speech-to-text, so read past small recognition mistakes.
            - Infer what the user is documenting (workday debrief, multi-year work history, an ongoing project/renovation log, a task/decision, or anything else) and shape the entry to fit it.
            - Be concise, concrete, and useful to the user later.
            - The title says what the interview turned out to be about, in 3 to 6 words. No quotation marks, no full stop, and do not start it with "Interview about".
            - Plain text, no markdown hashes. Start with a line "Title: <title>", then a blank line, then "Summary: <1-2 sentences>", then short section labels with "- " bullets that fit the subject. For a workday debrief use Done / Decisions / Blockers / Follow-ups; for a history use Timeline / Roles and projects / Key details / Open gaps; for a project/renovation use Timeline / Scope and phases / Decisions / Costs or people / Open items. Omit empty sections.
        """.trimIndent()
    }
}
