package com.ptu.campus.ui

import com.ptu.campus.R

/** Author and sponsorship copy lives here so it can be replaced without touching screen code. */
object AuthorSupportConfig {
    const val AUTHOR_NAME = "aplex"
    const val AUTHOR_INTRO = "一个喜欢折腾校园工具的学生开发者。"
    const val GITHUB_URL = "https://github.com/jbin5012-commits/PTU-campus"
    const val QQ_GROUP = "586395070"

    /** Optional sponsor-platform URL. Keep blank until a public platform link is ready. */
    const val SPONSOR_URL = ""

    /** Optional sponsor-code image. Set to zero to hide the code. */
    val SPONSOR_CODE_DRAWABLE = R.drawable.sponsor_code

    /**
     * 赞赏码的**默认**远程地址（集中在这里，别处不要再写死）。
     *
     * 远程配置 `author.sponsor_code_url` 合法时会被它覆盖；配置缺失、为空、
     * 或不是 https + raw.githubusercontent.com 时一律回退这个地址。
     * 页面仍然先显示包内的 [SPONSOR_CODE_DRAWABLE]，远程图加载成功后再替换。
     */
    const val SPONSOR_CODE_URL_DEFAULT =
        "https://raw.githubusercontent.com/jbin5012-commits/PTU-campus/main/app/src/main/res/drawable/sponsor_code.jpg"
}
