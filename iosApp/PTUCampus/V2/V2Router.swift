import Foundation
import SwiftUI

/// 五个页面之间的跳转请求。页面只读这个对象，不互相持有。
final class V2Router: ObservableObject {
    @Published var tab: V2Tab = .today

    /// 「我的」页里的「外观」选择即时生效，页面用它刷新。
    @Published var colorSchemeOverride: String = "auto"

    /// 请求日程页打开某一周（nil 表示跟随本周）。
    @Published var scheduleWeek: Int?

    /// 请求待办页切到某个筛选。
    @Published var todoFilter: V2TodoKind?

    /// 请求服务页直接打开某个服务。
    @Published var pendingService: ServiceDestination?

    func open(_ tab: V2Tab) {
        if self.tab != tab { self.tab = tab }
    }

    func openSchedule(week: Int?) {
        scheduleWeek = week
        open(.schedule)
    }

    func openTodo(_ filter: V2TodoKind?) {
        todoFilter = filter
        open(.todo)
    }

    func openService(_ destination: ServiceDestination) {
        pendingService = destination
        open(.services)
    }
}

/// 待办页的三个筛选（对应设计稿「全部 / 考试 / 作业」）。
enum V2TodoKind: String, CaseIterable, Identifiable {
    case all = "全部"
    case exam = "考试"
    case assignment = "作业"

    var id: String { rawValue }
}
