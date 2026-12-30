package ai.maytark.kinobot

import android.content.Context
import org.json.JSONObject

/**
 * What the confirmation dialog shows and speaks. Built from the exact tool call, so the
 * user sees who will be messaged, what will be said and what will be spent.
 */
class GateRequest(
    val tool: String,
    val title: String,
    val lines: List<String>,
    val speech: String
) {
    fun dialogText(): String {
        val sb = StringBuilder()
        sb.append(title)
        for (l in lines) {
            sb.append("\n• ").append(l)
        }
        return sb.toString()
    }
}

object Gate {

    /**
     * @param screenSourced the arguments came out of screen text. The gate then says so, on
     * top of showing the exact recipient, number, amount and message, so a line read off the
     * screen cannot quietly swap who is being messaged or how much is being paid.
     */
    fun build(
        context: Context,
        tool: String,
        a: JSONObject,
        screenSourced: Boolean = false
    ): GateRequest? {
        val base = baseRequest(context, tool, a) ?: return null
        if (!screenSourced) return base
        val lines = ArrayList(base.lines)
        lines.add(context.getString(R.string.gt2_screen_source))
        return GateRequest(
            base.tool,
            base.title,
            lines,
            base.speech + " " + context.getString(R.string.gt2_from_screen_tail)
        )
    }

    private fun baseRequest(context: Context, tool: String, a: JSONObject): GateRequest? {
        return when (tool) {
            "send_sms" -> {
                val to = a.optString("display").ifBlank { a.optString("number") }
                val msg = a.optString("message")
                if (to.isBlank() || msg.isBlank()) return null
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_sms_title),
                    listOf(context.getString(R.string.gt2_to_line, to), context.getString(R.string.gt2_text_line, msg)),
                    context.getString(R.string.gt2_sms_speech, to, msg)
                )
            }
            "place_call" -> {
                val to = a.optString("display").ifBlank { a.optString("number") }
                if (to.isBlank()) return null
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_call_title),
                    listOf(context.getString(R.string.gt2_call_to, to)),
                    context.getString(R.string.gt2_call_speech, to)
                )
            }
            "send_whatsapp" -> {
                val to = a.optString("display").ifBlank { a.optString("number") }
                val msg = a.optString("message")
                if (to.isBlank() || msg.isBlank()) return null
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_whatsapp_title),
                    listOf(context.getString(R.string.gt2_to_line, to), context.getString(R.string.gt2_text_line, msg), context.getString(R.string.gt2_chat_ready)),
                    context.getString(R.string.gt2_whatsapp_speech, to, msg)
                )
            }
            "set_alarm" -> {
                val whenText = a.optString("when").ifBlank {
                    String.format(java.util.Locale.US, "%d:%02d", a.optInt("hour", 7), a.optInt("minute", 0))
                }
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_alarm_title),
                    listOf(context.getString(R.string.gt2_time_line, whenText), context.getString(R.string.gt2_rings_not_clock)),
                    context.getString(R.string.gt2_alarm_speech, whenText)
                )
            }
            "set_timer" -> {
                val whenText = a.optString("when").ifBlank {
                    TimeWords.humanDuration(a.optInt("seconds", 60))
                }
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_timer_title),
                    listOf(context.getString(R.string.gt2_duration_line, whenText), context.getString(R.string.gt2_rings_own_app)),
                    context.getString(R.string.gt2_timer_speech, whenText)
                )
            }
            "take_photo" -> GateRequest(
                tool,
                context.getString(R.string.gt2_camera_title),
                listOf(context.getString(R.string.gt2_photo_saved)),
                context.getString(R.string.gt2_camera_speech)
            )
            "read_contacts" -> {
                val q = a.optString("query")
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_contacts_title),
                    listOf(if (q.isBlank()) context.getString(R.string.gt2_all_names) else context.getString(R.string.gt2_search_speech, q)),
                    context.getString(R.string.gt2_contacts_speech)
                )
            }
            "set_system_setting" -> {
                val setting = a.optString("setting")
                val on = a.optBoolean("enabled", true)
                val name = when (setting) {
                    "wifi" -> context.getString(R.string.gt2_wifi)
                    "bluetooth" -> context.getString(R.string.gt2_bluetooth)
                    "dnd" -> context.getString(R.string.gt2_dnd)
                    else -> setting
                }
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_system_title),
                    listOf(context.getString(R.string.gt2_toggle_title, name) + if (on) "" else context.getString(R.string.gt2_paren_close)),
                    context.getString(R.string.gt2_change_speech, name)
                )
            }
            "read_screen" -> GateRequest(
                tool,
                context.getString(R.string.gt2_read_screen_title),
                listOf(
                    context.getString(R.string.gt2_read_now),
                    context.getString(R.string.gt2_text_not_photo),
                    context.getString(R.string.gt2_shots_stay)
                ),
                context.getString(R.string.gt2_read_screen_speech)
            )
            "share_screen_frame" -> {
                val q = a.optString("question").ifBlank { context.getString(R.string.gt2_what_in_shot) }
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_shot_title),
                    listOf(
                        context.getString(R.string.gt2_first_time_leaves),
                        context.getString(R.string.gt2_whole_shot),
                        context.getString(R.string.gt2_question_line, q)
                    ),
                    context.getString(R.string.gt2_shot_speech)
                )
            }
            "read_screen_tree" -> GateRequest(
                tool,
                context.getString(R.string.gt2_read_tree_title),
                listOf(
                    context.getString(R.string.gt2_read_elements),
                    context.getString(R.string.gt2_uses_a11y),
                    context.getString(R.string.gt2_excluded_note)
                ),
                context.getString(R.string.gt2_read_tree_speech)
            )
            "tap_on_screen" -> {
                val target = a.optString("text")
                if (target.isBlank()) return null
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_tap_title),
                    listOf(context.getString(R.string.gt2_goal_line, target), context.getString(R.string.gt2_after_exclusions)),
                    context.getString(R.string.gt2_tap_speech, target)
                )
            }
            "type_on_screen" -> {
                val body = a.optString("text")
                if (body.isBlank()) return null
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_type_title),
                    listOf(context.getString(R.string.gt2_text_line, body), context.getString(R.string.gt2_after_exclusions)),
                    context.getString(R.string.gt2_type_speech, body)
                )
            }
            "open_payment_page" -> {
                val url = a.optString("url")
                if (url.isBlank()) return null
                val what = a.optString("description").ifBlank { context.getString(R.string.gt2_not_set) }
                val amount = a.optString("amount").ifBlank { context.getString(R.string.gt2_not_set) }
                GateRequest(
                    tool,
                    context.getString(R.string.gt2_pay_title),
                    listOf(context.getString(R.string.gt2_amount_line, amount), context.getString(R.string.gt2_what_line, what), context.getString(R.string.gt2_link_line, url)),
                    context.getString(R.string.gt2_pay_speech, amount, what)
                )
            }
            else -> null
        }
    }
}
