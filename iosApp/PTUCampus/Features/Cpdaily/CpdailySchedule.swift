import Foundation
import Shared
import UserNotifications

/// 本地提醒：iOS 上"自动巡检"不存在，只能做两件保守的事——
/// 1. 用户进入配置的签到时段时，发一条本地通知提醒去签到；
/// 2. 在页面上展示"下一个时段 / 剩余时间"。
///
/// 对应 Android 的 `CpdailySchedule.kt`（时段解析已放进 shared 的 `CpdailyWindows`，
/// 那部分是纯函数且有单测），这里只做 Date 相关的换算与通知发送。
enum CpdailySchedule {

    /// 下一个窗口开始时刻（严格大于 now）。
    static func nextWindowStart(windows: [CpdailyWindow], now: Date) -> Date? {
        if windows.isEmpty { return nil }
        let calendar: Calendar = Calendar.current
        let minute: Int = CpdailyFormat.minuteOfDay(date: now)
        var best: Date? = nil
        for window in windows {
            let target: Int = window.startMinInt
            var dayOffset: Int = 0
            if target <= minute { dayOffset = 1 }
            let base: Date = calendar.startOfDay(for: now)
            guard let day: Date = calendar.date(byAdding: .day, value: dayOffset, to: base) else { continue }
            guard let candidate: Date = calendar.date(byAdding: .minute, value: target, to: day) else { continue }
            if let current: Date = best {
                if candidate < current { best = candidate }
            } else {
                best = candidate
            }
        }
        return best
    }

    /// 当前所处窗口的结束时刻；不在窗口内返回 nil。
    static func currentWindowEnd(windows: [CpdailyWindow], now: Date) -> Date? {
        if windows.isEmpty { return nil }
        let calendar: Calendar = Calendar.current
        let minute: Int = CpdailyFormat.minuteOfDay(date: now)
        var best: Date? = nil
        for window in windows {
            let start: Int = window.startMinInt
            let end: Int = window.endMinInt
            var endDate: Date? = nil
            if start <= end {
                if minute >= start && minute <= end {
                    endDate = dateByAdding(minutes: end - minute, to: now, calendar: calendar)
                }
            } else if minute >= start {
                endDate = dateByAdding(minutes: 1440 - minute + end, to: now, calendar: calendar)
            } else if minute <= end {
                endDate = dateByAdding(minutes: end - minute, to: now, calendar: calendar)
            }
            if let value: Date = endDate {
                if let current: Date = best {
                    if value < current { best = value }
                } else {
                    best = value
                }
            }
        }
        return best
    }

    private static func dateByAdding(minutes: Int, to date: Date, calendar: Calendar) -> Date? {
        return calendar.date(byAdding: .minute, value: minutes, to: date)
    }

    static func isInWindow(windows: [CpdailyWindow], now: Date) -> Bool {
        if windows.isEmpty { return true }
        let minute: Int32 = Int32(CpdailyFormat.minuteOfDay(date: now))
        return CpdailyShared.inWindow(windows, minuteOfDay: minute)
    }

    static func remainingText(until date: Date, now: Date) -> String {
        let seconds: TimeInterval = date.timeIntervalSince(now)
        if seconds <= 0 { return "已结束" }
        let total: Int = Int(seconds)
        let hours: Int = total / 3600
        let minutes: Int = (total % 3600) / 60
        if hours > 0 {
            return String(hours) + " 小时 " + String(minutes) + " 分钟后结束"
        }
        return String(max(1, minutes)) + " 分钟后结束"
    }

    // MARK: - 通知

    /// 申请通知权限（只在用户主动开启提醒时调用）。
    static func requestAuthorization() async -> Bool {
        do {
            let granted: Bool = try await UNUserNotificationCenter.current()
                .requestAuthorization(options: [.alert, .sound, .badge])
            return granted
        } catch {
            return false
        }
    }

    /// 下一次时段的提醒：内容固定、identifier 固定，重复调用只替换不叠加。
    static func scheduleWindowReminder(nextStart: Date?) async {
        let center: UNUserNotificationCenter = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: ["cpdaily.window"])
        guard let start: Date = nextStart else { return }
        let seconds: TimeInterval = start.timeIntervalSinceNow
        if seconds <= 0 || seconds > 60 * 60 * 24 * 7 { return }

        let content: UNMutableNotificationContent = UNMutableNotificationContent()
        content.title = "今日校园签到时段"
        content.body = "现在可以打开 PTU Campus 查看待办签到任务"
        content.sound = UNNotificationSound.default

        let interval: TimeInterval = max(1, seconds)
        let trigger: UNTimeIntervalNotificationTrigger = UNTimeIntervalNotificationTrigger(
            timeInterval: interval,
            repeats: false
        )
        let request: UNNotificationRequest = UNNotificationRequest(identifier: "cpdaily.window",
                                                                  content: content,
                                                                  trigger: trigger)
        do {
            try await center.add(request)
        } catch {
            // 通知失败不影响主流程。
        }
    }

    static func cancelReminders() {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["cpdaily.window"])
    }
}
