import Foundation
import UserNotifications

/// Thin wrapper around local notifications. Every call reports whether the
/// request was actually accepted; nothing here pretends a reminder was set.
final class NotificationScheduler {
    static let shared = NotificationScheduler()
    private let center = UNUserNotificationCenter.current()

    func cancel(id: String) {
        center.removePendingNotificationRequests(withIdentifiers: [id])
        center.removeDeliveredNotifications(withIdentifiers: [id])
    }

    /// Completion receives nil on success, otherwise a user-facing Chinese message.
    func schedule(id: String, title: String, body: String, at date: Date?, leadMinutes: Int,
                  completion: @escaping (String?) -> Void) {
        center.removePendingNotificationRequests(withIdentifiers: [id])
        guard leadMinutes > 0 else {
            completion(nil)
            return
        }
        guard let date = date else {
            completion("未设置有效时间，未安排提醒")
            return
        }
        let fireDate = date.addingTimeInterval(-Double(leadMinutes) * 60)
        guard fireDate > Date() else {
            completion(nil) // already inside the lead window; nothing useful to schedule
            return
        }
        center.requestAuthorization(options: [.alert, .sound]) { [weak self] granted, error in
            guard let self = self else { return }
            if let error = error {
                completion("通知权限请求失败：\(error.localizedDescription)")
                return
            }
            guard granted else {
                completion("系统未允许通知，提醒未设置")
                return
            }
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = body
            content.sound = .default
            let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: fireDate)
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
            let request = UNNotificationRequest(identifier: id, content: content, trigger: trigger)
            self.center.add(request) { error in
                if let error = error {
                    completion("提醒安排失败：\(error.localizedDescription)")
                } else {
                    completion(nil)
                }
            }
        }
    }

    func cancelAll() {
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
    }
}
