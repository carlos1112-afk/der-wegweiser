package de.wegweiser.core.gamification

import kotlinx.serialization.Serializable

@Serializable
enum class RewardSourceStatus {
    live,
    demo_local,
    unavailable,
}

@Serializable
enum class RewardSourceKind {
    token_quiz,
    daily_wheel,
    voucher_redeem,
    ads,
    offerwall,
    in_app_purchase,
    ride_bonus,
    station_bonus,
    quest,
    leaderboard,
}

@Serializable
data class RewardSource(
    val kind: RewardSourceKind,
    val status: RewardSourceStatus,
    val displayName: String,
)

/** Default matrix: only proven server paths start as live-capable; others unavailable until evidence. */
object DefaultRewardMatrix {
    val sources: List<RewardSource> = listOf(
        RewardSource(RewardSourceKind.token_quiz, RewardSourceStatus.live, "Token-Quiz"),
        RewardSource(RewardSourceKind.daily_wheel, RewardSourceStatus.live, "Tägliches Rad"),
        RewardSource(RewardSourceKind.voucher_redeem, RewardSourceStatus.live, "Gutschein-Einlösung"),
        RewardSource(RewardSourceKind.ads, RewardSourceStatus.unavailable, "Werbung"),
        RewardSource(RewardSourceKind.offerwall, RewardSourceStatus.unavailable, "Offerwall"),
        RewardSource(RewardSourceKind.in_app_purchase, RewardSourceStatus.unavailable, "In-App-Kauf"),
        RewardSource(RewardSourceKind.ride_bonus, RewardSourceStatus.unavailable, "Fahrt-Bonus"),
        RewardSource(RewardSourceKind.station_bonus, RewardSourceStatus.unavailable, "Stations-Bonus"),
        RewardSource(RewardSourceKind.quest, RewardSourceStatus.demo_local, "Quests"),
        RewardSource(RewardSourceKind.leaderboard, RewardSourceStatus.demo_local, "Rangliste"),
    )
}
