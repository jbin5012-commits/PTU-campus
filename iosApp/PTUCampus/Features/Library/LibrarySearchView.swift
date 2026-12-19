//
//  LibrarySearchView.swift
//  PTUCampus
//
//  "馆藏检索"页：输入关键词 → 结果列表 → 点开看馆藏状态。
//
//  数据来源：`POST /find/unify/search`（结果里的 physicalCount 是物理馆藏册数），
//  点开某条时再调 `POST /find/unify/getPItemAndOnShelfCountAndDuxiuImageUrl`
//  补上"在架可借"册数（shared 里 enrichBook + shelfState 生成状态文案）。
//

import SwiftUI

struct LibrarySearchView: View {

    @ObservedObject var service: LibraryService
    @State private var expandedId: String = ""

    var body: some View {
        VStack(spacing: 0) {
            searchBar
            Divider()
            content
        }
    }

    // MARK: - 搜索栏

    private var searchBar: some View {
        HStack(spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .foregroundColor(.secondary)
                TextField("书名 / 作者 / ISBN", text: $service.keyword)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .submitLabel(.search)
                    .onSubmit {
                        Task { await service.search(reset: true) }
                    }
                if !service.keyword.isEmpty {
                    Button {
                        service.keyword = ""
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundColor(.secondary)
                    }
                    .buttonStyle(PlainButtonStyle())
                }
            }
            .padding(10)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(AppTheme.subtle))

            Button {
                Task { await service.search(reset: true) }
            } label: {
                Text("检索")
                    .font(.footnote.weight(.semibold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 11)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(Color.ptuBlue))
            }
            .buttonStyle(PlainButtonStyle())
            .disabled(service.isWorking)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }

    // MARK: - 结果

    @ViewBuilder
    private var content: some View {
        if service.isWorking && service.searchResults.isEmpty {
            LibraryLoadingView(hint: service.workingHint)
        } else if !service.searchHasRun {
            ScrollView {
                VStack(spacing: 14) {
                    EmptyStateView(icon: "books.vertical",
                                   title: "馆藏检索",
                                   message: "支持按书名、作者、ISBN 或索书号检索图书馆馆藏，\n结果可查看在架可借数量。")
                    quickTips
                }
                .padding(16)
            }
        } else {
            ScrollView {
                VStack(spacing: 12) {
                    if !service.errorText.isEmpty {
                        LibraryErrorBanner(text: service.errorText) {
                            Task { await service.search(reset: true) }
                        }
                    }
                    if service.searchResults.isEmpty {
                        EmptyStateView(icon: "magnifyingglass",
                                       title: "没有找到结果",
                                       message: "换个关键词试试，或到图书馆网站查看更多资源。")
                    } else {
                        ForEach(service.searchResults, id: \.recordId) { (book: LibrarySearchBook) in
                            LibraryBookCard(book: book,
                                            expanded: expandedId == book.recordId,
                                            loading: service.enrichingTarget == book.recordId) {
                                toggle(book)
                            }
                        }
                        if service.hasMoreSearch {
                            Button {
                                Task { await service.search(reset: false) }
                            } label: {
                                Text(service.isWorking ? "正在加载…" : "加载更多")
                                    .font(.footnote.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12)
                                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(AppTheme.card))
                            }
                            .buttonStyle(PlainButtonStyle())
                            .disabled(service.isWorking)
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
        }
    }

    private var quickTips: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("检索技巧")
                .font(.subheadline.weight(.semibold))
            Label("输入完整书名命中率最高，例如《数据结构》", systemImage: "text.book.closed")
            Label("按作者检索：直接输入作者姓名", systemImage: "person")
            Label("按 ISBN：直接输入 13 位数字", systemImage: "number")
            Label("点开结果可查看在架可借册数与索书号", systemImage: "books.vertical")
        }
        .font(.caption)
        .foregroundColor(.secondary)
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }

    private func toggle(_ book: LibrarySearchBook) {
        if expandedId == book.recordId {
            expandedId = ""
            return
        }
        expandedId = book.recordId
        if book.onShelfCount < 0 {
            Task { await service.selectBook(book) }
        }
    }
}

// MARK: - 结果卡片

struct LibraryBookCard: View {
    let book: LibrarySearchBook
    let expanded: Bool
    let loading: Bool
    let onTap: () -> Void

    var body: some View {
        // 卡片本身用 onTapGesture 展开，而不是再包一层 Button：
        // Button 内部的文字会继承按钮的默认前景色，导致 .foregroundColor(.primary) 失效。
        cardBody
            .contentShape(Rectangle())
            .onTapGesture(perform: onTap)
    }

    private var cardBody: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 10) {
                coverPlaceholder
                VStack(alignment: .leading, spacing: 4) {
                    Text(book.title.isEmpty ? "（无题名）" : book.title)
                        .font(.footnote.weight(.semibold))
                        .foregroundColor(.primary)
                        .lineLimit(3)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                    if !book.author.isEmpty {
                        Text(book.author)
                            .font(.caption)
                            .foregroundColor(.secondary)
                            .lineLimit(1)
                    }
                    if !publisherLine.isEmpty {
                        Text(publisherLine)
                            .font(.caption2)
                            .foregroundColor(.secondary)
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                Image(systemName: expanded ? "chevron.up" : "chevron.down")
                    .font(.caption)
                    .foregroundColor(.secondary)
            }

            HStack(spacing: 6) {
                stateTag
                if !book.docType.isEmpty {
                    LibraryTag(text: book.docType, color: .ptuPurple)
                }
                Spacer(minLength: 0)
            }

            if expanded {
                Divider()
                detailRows
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private var coverPlaceholder: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .fill(Color.ptuBlue.opacity(0.10))
                .frame(width: 42, height: 56)
            Image(systemName: "book.closed")
                .foregroundColor(.ptuBlue)
        }
    }

    private var publisherLine: String {
        var parts: [String] = []
        if !book.publisher.isEmpty { parts.append(book.publisher) }
        if !book.publishYear.isEmpty { parts.append(book.publishYear) }
        return parts.joined(separator: " · ")
    }

    /// 馆藏状态：优先用 shared 拼好的文案；还没查过时用物理馆藏数兜底。
    @ViewBuilder
    private var stateTag: some View {
        if loading {
            LibraryTag(text: "正在查询馆藏…", color: .ptuBlue)
        } else if !book.shelfState.isEmpty {
            if book.onShelfCount > 0 {
                LibraryTag(text: book.shelfState, color: .ptuGreen)
            } else if book.onShelfCount == 0 {
                LibraryTag(text: book.shelfState, color: .ptuRed)
            } else {
                LibraryTag(text: book.shelfState, color: .ptuOrange)
            }
        } else if book.physicalCount > 0 {
            LibraryTag(text: "馆藏 " + String(book.physicalCount) + " 册", color: .ptuOrange)
        } else {
            LibraryTag(text: "暂无馆藏信息", color: .ptuOrange)
        }
    }

    private var detailRows: some View {
        VStack(alignment: .leading, spacing: 6) {
            row("索书号", book.callNo)
            row("ISBN", book.isbn)
            row("文献类型", book.docType.isEmpty ? book.docName : book.docType)
            row("在架可借", book.onShelfCount >= 0 ? String(book.onShelfCount) + " 册" : "正在查询…")
            if book.physicalCount > 0 {
                row("馆藏册数", String(book.physicalCount) + " 册")
            }
            if book.eCount > 0 {
                row("电子资源", String(book.eCount) + " 种")
            }
            if !book.summary.isEmpty {
                summaryBlock
            }
        }
    }

    private var summaryBlock: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("简介")
                .font(.caption2.weight(.semibold))
                .foregroundColor(.secondary)
            Text(book.summary)
                .font(.caption2)
                .foregroundColor(.secondary)
                .lineLimit(6)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.top, 2)
    }

    @ViewBuilder
    private func row(_ label: String, _ value: String) -> some View {
        if !value.isEmpty {
            HStack(alignment: .top, spacing: 10) {
                Text(label)
                    .font(.caption2)
                    .foregroundColor(.secondary)
                    .frame(width: 56, alignment: .leading)
                Text(value)
                    .font(.caption2)
                    .foregroundColor(.primary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }
}
