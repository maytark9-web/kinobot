package ai.maytark.kinobot

/**
 * What a shortcut chip asks for. The model chips need the key and the network; the tool
 * chips run on the phone. [systemExtra] is appended to the assistant's system prompt for
 * that one turn, so the answer has the right shape without changing the app's behaviour.
 */
enum class ChipMode(val systemExtra: String) {
    NORMAL(""),
    CODE(
        "The user is asking about programming. Answer like a careful senior engineer: " +
            "give the fix first, then the code, then one line on why it works. Arabic unless the code needs otherwise."
    ),
    DATA(
        "The user wants data analysis. Work only from the data they gave you: state what the columns " +
            "or fields are, then the finding, then what it means. If the data is missing or too small, say so " +
            "plainly instead of inventing numbers. Arabic."
    ),
    THINK(
        "Think out loud before answering: list your steps as short numbered lines, then give the answer " +
            "in one closing paragraph. Arabic."
    )
}
