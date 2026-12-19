//
//  LibraryHistoryView.swift
//  PTUCampus
//
//  借阅历史 / 欠费记录弹窗。历史支持按日期区间筛选（"近一年" / "全部" 快捷按钮）。
//

import SwiftUI

struct LibraryHistoryView: View {

    @ObservedObject var service: LibraryService
    @Environment(\.presentationMode) private var presentationMode

    var body: some View {
        NavigationView {
            VStack(spacing: 0) {
                rangeBar
                Divider()
                content
            }
            .background(AppTheme.pageBackground.ignoresSafeArea())
            .navigationTitle("借阅历史")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button("完成") {
                        presentationMode.wrappedValue.dismiss()
                    }
                }
                ToolbarItem(placement: .navigationBarTrailing) {
                    Menu {
                        Button("最近一年") {
                            applyRange(days: 365)
                        }
                        Button("最近半年") {
                            applyRange(days: 180)
                        }
                        Button("最近一个月") {
                            applyRange(days: 30)
                        }
                        Button("不限日期") {
                            service.historyStartDay = ""
                            service.historyEndDay = LibraryService.todayDay()
                        }
                    } label: {
                        Image(systemName: "calendar")
                    }
                }
            }
        }
        .navigationViewStyle(.stack)
        .onAppear {
            if service.history.isEmpty {
                Task { await service.loadHistory(reset: true) }
            }
        }
    }

    // MARK: - 筛选条

    private var rangeBar: some View {
        HStack(spacing: 10) {
            DatePicker("起始",
                       selection: bindingFor(\.historyStartDay),
                       displayedComponents: .date)
                .datePickerStyle(.compact)
                .labelsHidden()
            Text("至")
                .font(.caption)
                .foregroundColor(.secondary)
            DatePicker("截止",
                       selection: bindingFor(\.historyEndDay),
                       displayedComponents: .date)
                .datePickerStyle(.compact)
                .labelsHidden()
            Spacer(minLength: 0)
            Button {
                Task { await service.loadHistory(reset: true) }
            } label: {
                Text("查询")
                    .font(.footnote.weight(.semibold))
            }
            .disabled(service.isWorking)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }

    /// 把 service 上的 "yyyy-MM-dd" 字符串绑成 DatePicker 需要的 Date。
    ///
    /// 读取时依赖 `service.historyStartDay / historyEndDay` 这两个 `@Published`：
    /// View 在 `body` 里使用它们，service 一改就会重新求值，DatePicker 随之刷新。
    /// （不要用 `service.publisher(for:)`，`@ObservedObject` 观察泛型基类型时
    /// 编译器无法推导出 Publisher 类型。）
    private func bindingFor(_ keyPath: ReferenceWritableKeyPath<LibraryService, String>) -> Binding<Date> {
        return Binding<Date>(
            get: {
                return LibraryDateFormat.date(from: self.service[keyPath: keyPath]) ?? Date()
            },
            set: { (value: Date) in
                self.service[keyPath: keyPath] = LibraryDateFormat.text(from: value)
            }
        )
    }

    private func applyRange(days: Int) {
        let end: Date = Date()
        let start: Date = end.addingTimeInterval(-Double(days) * 86400.0)
        service.historyEndDay = LibraryDateFormat.text(from: end)
        service.historyStartDay = LibraryDateFormat.text(from: start)
    }

    // MARK: - 内容

    @ViewBuilder
    private var content: some View {
        if service.isWorking && service.history.isEmpty {
            LibraryLoadingView(hint: service.workingHint)
        } else {
            ScrollView {
                VStack(spacing: 12) {
                    if !service.errorText.isEmpty {
                        LibraryErrorBanner(text: service.errorText) {
                            Task { await service.loadHistory(reset: true) }
                        }
                    }
                    if service.history.isEmpty {
                        EmptyStateView(icon: "clock.arrow.circlepath",
                                       title: "没有借阅记录",
                                       message: "所选时间段内没有借还记录。")
                    } else {
                        Text("共 " + String(service.historyTotal) + " 条")
                            .font(.caption)
                            .foregroundColor(.secondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        ForEach(Array(service.history.enumerated()), id: \.offset) { index, record in
                            historyRow(record)
                        }
                        if service.hasMoreHistory {
                            Button {
                                Task { await service.loadHistory(reset: false) }
                            } label: {
                                Text(service.isWorking ? "正在加载…" : "加载更多")
                                    .font(.footnote.weight(.semibold))
                            }
                            .disabled(service.isWorking)
                        }
                    }
                }
                .padding(16)
            }
        }
    }

    private func historyRow(_ record: LibraryLoanHistory) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(record.title.isEmpty ? "（无题名）" : record.title)
                .font(.footnote.weight(.semibold))
                .fixedSize(horizontal: false, vertical: true)
            if !record.author.isEmpty {
                Text(record.author)
                    .font(.caption)
                    .foregroundColor(.secondary)
            }
            HStack(spacing: 10) {
                Text("借出 " + (record.loanDate.isEmpty ? "—" : record.loanDate))
                Text("应还 " + (record.dueDate.isEmpty ? "—" : record.dueDate))
                Text("实还 " + (record.returnDate.isEmpty ? "—" : record.returnDate))
            }
            .font(.caption2)
            .foregroundColor(.secondary)
            if !record.callNo.isEmpty || !record.locationName.isEmpty {
                HStack(spacing: 8) {
                    if !record.locationName.isEmpty {
                        Text(record.locationName)
                    }
                    if !record.callNo.isEmpty {
                        Text("索书号 " + record.callNo)
                    }
                }
                .font(.caption2)
                .foregroundColor(.secondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: 12)
    }
}

// MARK: - 欠费记录

struct LibraryDebtHistoryView: View {

    @ObservedObject var service: LibraryService
    @Environment(\.presentationMode) private var presentationMode

    var body: some View {
        NavigationView {
            ScrollView {
                VStack(spacing: 12) {
                    HStack {
                        Text("未缴合计")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                        Spacer()
                        Text("¥ " + service.debtTotal)
                            .font(.headline)
                            .foregroundColor(service.debts.isEmpty ? .ptuGreen : .ptuRed)
                    }
                    .card()

                    if !service.errorText.isEmpty {
                        LibraryErrorBanner(text: service.errorText) {
                            Task { await service.refreshHome(silent: true) }
                        }
                    }

                    if service.debts.isEmpty {
                        EmptyStateView(icon: "checkmark.seal",
                                       title: "没有欠费",
                                       message: "当前没有未缴的罚款或超期费用。")
                    } else {
                        ForEach(Array(service.debts.enumerated()), id: \.offset) { index, debt in
                            debtRow(debt)
                        }
                    }

                    if !service.debtHistory.isEmpty && !service.debts.isEmpty {
                        Text("历史扣费记录")
                            .font(.subheadline.weight(.semibold))
                            .frame(maxWidth: .infinity, alignment: .leading)
                        ForEach(Array(service.debtHistory.enumerated()), id: \.offset) { index, debt in
                            debtRow(debt)
                        }
                    }
                }
                .padding(16)
            }
            .background(AppTheme.pageBackground.ignoresSafeArea())
            .navigationTitle("欠费记录")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button("完成") {
                        presentationMode.wrappedValue.dismiss()
                    }
                }
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button {
                        Task { await service.loadDebtHistory(reset: true) }
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                }
            }
        }
        .navigationViewStyle(.stack)
        .onAppear {
            if service.debtHistory.isEmpty {
                Task { await service.loadDebtHistory(reset: true) }
            }
        }
    }

    private func debtRow(_ debt: LibraryDebt) -> some View {
        HStack(alignment: .top, spacing: 10) {
            VStack(alignment: .leading, spacing: 3) {
                Text(debt.name.isEmpty ? "费用" : debt.name)
                    .font(.footnote.weight(.semibold))
                if !debt.title.isEmpty {
                    Text(debt.title)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                        .lineLimit(2)
                }
                HStack(spacing: 8) {
                    if !debt.state.isEmpty {
                        Text(debt.state)
                    }
                    if !debt.date.isEmpty {
                        Text(debt.date)
                    }
                    if !debt.remark.isEmpty {
                        Text(debt.remark)
                    }
                }
                .font(.caption2)
                .foregroundColor(.secondary)
            }
            Spacer(minLength: 0)
            Text("¥" + debt.amount)
                .font(.footnote.weight(.semibold))
                .foregroundColor(.ptuRed)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(padding: 12)
    }
}

// MARK: - 日期格式

enum LibraryDateFormat {

    private static func formatter() -> DateFormatter {
        let formatter: DateFormatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        formatter.timeZone = TimeZone.current
        return formatter
    }

    static func text(from date: Date) -> String {
        return formatter().string(from: date)
    }

    static func date(from text: String) -> Date? {
        if text.isEmpty { return nil }
        return formatter().date(from: text)
    }
}
