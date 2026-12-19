//
//  LibraryLoansView.swift
//  PTUCampus
//
//  "我的借阅"页：读者卡 → 提醒 → 当前借阅（可续借）→ 现刊借阅 → 欠费。
//

import SwiftUI

struct LibraryLoansView: View {

    @ObservedObject var service: LibraryService
    @Binding var showHistory: Bool
    @Binding var showDebtHistory: Bool

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                readerCard
                if !service.errorText.isEmpty {
                    LibraryErrorBanner(text: service.errorText) {
                        Task { await service.refreshHome(silent: false) }
                    }
                }
                if !service.branchNotice.isEmpty {
                    NoticeBanner(text: service.branchNotice)
                }
                alertList
                summaryRow
                loansCard
                if !service.issuedLoans.isEmpty {
                    issueLoansCard
                }
                debtsCard
                footer
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 32)
        }
        .refreshable {
            await service.refreshHome(silent: true)
        }
    }

    // MARK: - 读者卡

    private var readerCard: some View {
        HStack(alignment: .top, spacing: 12) {
            ZStack {
                Circle()
                    .fill(Color.ptuBlue.opacity(0.14))
                    .frame(width: 48, height: 48)
                Text(avatarText)
                    .font(.headline.weight(.bold))
                    .foregroundColor(.ptuBlue)
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(displayName)
                    .font(.headline)
                Text(cardLine)
                    .font(.caption)
                    .foregroundColor(.secondary)
                if !detailLine.isEmpty {
                    Text(detailLine)
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }
            Spacer(minLength: 0)
            if service.debtTotal != "0" && service.debtTotal != "0.00" {
                LibraryTag(text: "欠费 ¥" + service.debtTotal,
                           color: .ptuRed)
            }
        }
        .card()
    }

    private var displayName: String {
        if let reader: LibraryReader = service.reader {
            return reader.displayName
        }
        if !service.signedInAccount.isEmpty {
            return service.signedInAccount
        }
        return "读者"
    }

    private var avatarText: String {
        let first: Character? = displayName.first
        if let value: Character = first {
            return String(value)
        }
        return "读"
    }

    private var cardLine: String {
        if let reader: LibraryReader = service.reader {
            if !reader.cardNo.isEmpty {
                return "证号 " + reader.cardNo
            }
        }
        if !service.signedInAccount.isEmpty {
            return "学号 " + service.signedInAccount
        }
        return ""
    }

    private var detailLine: String {
        guard let reader: LibraryReader = service.reader else { return "" }
        var parts: [String] = []
        if !reader.department.isEmpty { parts.append(reader.department) }
        if !reader.readerType.isEmpty { parts.append(reader.readerType) }
        if !reader.expireDate.isEmpty { parts.append("有效期 " + reader.expireDate) }
        return parts.joined(separator: " · ")
    }

    // MARK: - 提醒

    private var alertList: some View {
        VStack(spacing: 8) {
            ForEach(Array(service.alerts.enumerated()), id: \.offset) { index, alert in
                LibraryAlertRow(alert: alert)
            }
        }
    }

    // MARK: - 概览

    private var summaryRow: some View {
        HStack(spacing: 10) {
            StatCard(value: String(service.loanTotal > 0 ? service.loanTotal : service.loans.count),
                     label: "在借",
                     icon: "book.fill",
                     color: .ptuBlue)
            StatCard(value: service.debtTotal.isEmpty ? "0" : service.debtTotal,
                     label: "欠费(元)",
                     icon: "yensign.circle.fill",
                     color: service.debts.isEmpty ? .ptuGreen : .ptuRed)
            StatCard(value: String(urgentCount),
                     label: "临期/超期",
                     icon: "exclamationmark.clock.fill",
                     color: urgentCount > 0 ? .ptuOrange : .ptuGreen)
        }
    }

    private var urgentCount: Int {
        var count: Int = 0
        for alert in service.alerts {
            if alert.level >= 1 {
                count += 1
            }
        }
        return count
    }

    // MARK: - 当前借阅

    private var loansCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("当前借阅")
                    .font(.subheadline.weight(.semibold))
                Spacer()
                Text("共 " + String(service.loanTotal) + " 条")
                    .font(.caption)
                    .foregroundColor(.secondary)
                Button {
                    showHistory = true
                } label: {
                    Text("借阅历史")
                        .font(.caption.weight(.semibold))
                }
            }

            if service.loans.isEmpty {
                Text(service.isWorking ? "正在加载…" : "暂时没有在借图书")
                    .font(.footnote)
                    .foregroundColor(.secondary)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .padding(.vertical, 16)
            } else {
                ForEach(Array(service.loans.enumerated()), id: \.offset) { index, loan in
                    LibraryLoanRow(loan: loan,
                                   today: LibraryService.todayDay(),
                                   renewing: service.isRenewing(loan),
                                   onRenew: {
                                       Task { await service.renew(loan) }
                                   })
                }
                if service.hasMoreLoans {
                    Button {
                        Task { await service.loadMoreLoans() }
                    } label: {
                        Text(service.isWorking ? "正在加载…" : "加载更多")
                            .font(.footnote.weight(.semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                    }
                    .buttonStyle(PlainButtonStyle())
                    .disabled(service.isWorking)
                }
            }
        }
        .card()
    }

    // MARK: - 现刊借阅

    private var issueLoansCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("现刊借阅")
                .font(.subheadline.weight(.semibold))
            ForEach(Array(service.issuedLoans.enumerated()), id: \.offset) { index, loan in
                VStack(alignment: .leading, spacing: 4) {
                    Text(loan.title.isEmpty ? "（无题名）" : loan.title)
                        .font(.footnote.weight(.semibold))
                        .lineLimit(2)
                    HStack(spacing: 10) {
                        if !loan.loanDate.isEmpty {
                            Text("借出 " + loan.loanDate)
                        }
                        if !loan.dueDate.isEmpty {
                            Text("应还 " + loan.dueDate)
                        }
                    }
                    .font(.caption2)
                    .foregroundColor(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .card()
    }

    // MARK: - 欠费

    private var debtsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("欠费")
                    .font(.subheadline.weight(.semibold))
                Spacer()
                Button {
                    showDebtHistory = true
                } label: {
                    Text("明细")
                        .font(.caption.weight(.semibold))
                }
            }
            if service.debts.isEmpty {
                Text("没有未缴费用")
                    .font(.footnote)
                    .foregroundColor(.secondary)
            } else {
                ForEach(Array(service.debts.enumerated()), id: \.offset) { index, debt in
                    HStack(alignment: .top, spacing: 8) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(debt.name.isEmpty ? "费用" : debt.name)
                                .font(.footnote.weight(.semibold))
                            if !debt.title.isEmpty {
                                Text(debt.title)
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                                    .lineLimit(2)
                            }
                            if !debt.date.isEmpty {
                                Text(debt.date)
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            }
                        }
                        Spacer(minLength: 0)
                        Text("¥" + debt.amount)
                            .font(.footnote.weight(.semibold))
                            .foregroundColor(.ptuRed)
                    }
                }
                HStack {
                    Spacer()
                    Text("合计 ¥" + service.debtTotal)
                        .font(.footnote.weight(.semibold))
                        .foregroundColor(.ptuRed)
                }
            }
        }
        .card()
    }

    private var footer: some View {
        VStack(spacing: 6) {
            Text("数据来自图书馆借阅系统，如有疑问请联系图书馆流通部")
                .font(.caption2)
                .foregroundColor(.secondary)
                .multilineTextAlignment(.center)
            Button {
                Task { await service.refreshDecor() }
            } label: {
                Text(service.isWorking ? "刷新中…" : "刷新")
                    .font(.footnote.weight(.semibold))
            }
            .disabled(service.isWorking)
        }
        .padding(.top, 4)
    }
}

// MARK: - 单条借阅

struct LibraryLoanRow: View {
    let loan: LibraryLoan
    /// 今天（yyyy-MM-dd），由列表统一算一次，避免每行各自取系统时间。
    let today: String
    let renewing: Bool
    let onRenew: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 8) {
                Text(loan.title.isEmpty ? "（无题名）" : loan.title)
                    .font(.footnote.weight(.semibold))
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                dueTag
            }
            if !loan.author.isEmpty {
                Text(loan.author)
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
            }
            HStack(spacing: 10) {
                if !loan.loanDate.isEmpty {
                    Text("借出 " + loan.loanDate)
                }
                if !loan.dueDate.isEmpty {
                    Text("应还 " + loan.dueDate)
                }
                if !loan.renewTimes.isEmpty {
                    Text("续借 " + loan.renewTimes + " 次")
                }
            }
            .font(.caption2)
            .foregroundColor(.secondary)

            if !loan.locationName.isEmpty || !loan.callNo.isEmpty {
                HStack(spacing: 8) {
                    if !loan.locationName.isEmpty {
                        Text(loan.locationName)
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                    if !loan.callNo.isEmpty {
                        Text("索书号 " + loan.callNo)
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                }
            }

            HStack(spacing: 10) {
                if !loan.onlineReturn.isEmpty {
                    LibraryTag(text: "归还办理中", color: .ptuPurple)
                }
                if !loan.isRequested.isEmpty {
                    LibraryTag(text: "已被预约", color: .ptuOrange)
                }
                Spacer(minLength: 0)
                Button(action: onRenew) {
                    HStack(spacing: 4) {
                        if renewing {
                            ProgressView()
                                .scaleEffect(0.6)
                        }
                        Text(renewing ? "续借中…" : "续借")
                            .font(.caption.weight(.semibold))
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Capsule().fill(Color.ptuBlue.opacity(0.12)))
                }
                .buttonStyle(PlainButtonStyle())
                .disabled(renewing)
            }
        }
        .padding(.vertical, 6)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var dueTag: some View {
        let text: String = LibraryShared.dueText(loan.dueDate, today: today)
        let remain: Int? = LibraryShared.daysRemaining(loan.dueDate, today: today)
        var color: Color = .ptuBlue
        if let days: Int = remain {
            if days < 0 {
                color = .ptuRed
            } else if days <= 3 {
                color = .ptuOrange
            } else {
                color = .ptuGreen
            }
        }
        let label: String = text.isEmpty ? ("应还 " + loan.dueDate) : text
        return LibraryTag(text: label, color: color)
    }
}
