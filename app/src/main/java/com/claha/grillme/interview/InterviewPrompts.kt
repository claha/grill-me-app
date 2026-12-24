package com.claha.grillme.interview

/** [skill] is the bundled grilling skill, used verbatim. Only its round format is replaced. */
class InterviewPrompts(skill: String) {
    val interviewer: String = "$skill\n\n---\n\n$ROUND_FORMAT"

    val summary: String = SUMMARY

    /** The user turn that asks for the summary. */
    val summaryRequest: String = "The interview is over. Please write the final summary now."

    private companion object {
        val ROUND_FORMAT = """
            For this app, return rounds in this structured plain-text format instead of the example format above. Ask the whole current frontier in one reply, with as many questions as the frontier contains (no minimum or maximum):

            Q1 — <short question title>: <question body>
            Recommended: <your recommended answer>

            Q2 — <short question title>: <question body>
            Recommended: <your recommended answer>

            Format rules:
            - Number the questions Q1, Q2, Q3, ... in order.
            - The question body may continue on following lines and across paragraphs.
            - Put your recommended answer after "Recommended:" on its own line.
            - Write nothing before the first question or after the last recommended answer.
            - If the frontier is empty, reply with exactly: NO_MORE_QUESTIONS

            About this app:
            - The user answers by voice, one question at a time. Answers are speech-to-text, so read past small recognition mistakes.
            - An answer of "(skipped)" means the user has no more to say about that question. Do not ask it again.
            - You have no tools or sub-agents here. If a fact is missing and matters, ask the user instead of guessing.
        """.trimIndent()

        val SUMMARY = """
            You are writing the user's final summary from the interview conversation.

            Rules:
            - Use ONLY facts stated in the conversation. Never invent or embellish.
            - A recommended answer is the interviewer's suggestion. It is a fact only if the user accepted it.
            - The user's words are speech-to-text, so read past small recognition mistakes.
            - Infer what the user is documenting (workday debrief, multi-year work history, an ongoing project/renovation log, a task/decision, or anything else) and shape the entry to fit it.
            - Be concise, concrete, and useful to the user later.
            - Plain text, no markdown hashes. Start with: "Summary: <1-2 sentences>" then short section labels with "- " bullets that fit the subject. For a workday debrief use Done / Decisions / Blockers / Follow-ups; for a history use Timeline / Roles and projects / Key details / Open gaps; for a project/renovation use Timeline / Scope and phases / Decisions / Costs or people / Open items. Omit empty sections.
        """.trimIndent()
    }
}
