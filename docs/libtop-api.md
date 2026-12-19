# 图书馆接口逆向（mptu.ic.libtop.com 空间预约 + mfindptu.libsp.cn 馆藏检索）

> 来源：2026-12-19 对网页端两份 HAR 抓包与前端 JS（`assets_reserve-*.js`、`assets_myReserve-*.js`、`assets_room-*.js`）的静态分析。
> 样例均已脱敏；真实姓名、学号、手机号、JWT 不入仓。

## 一、空间预约（libtop）

### 登录链路

1. 打开智慧莆院统一认证：
   `https://oss.ptu.edu.cn/api/auth/cas/login?clientId=116db095-51ea-4a1a-ac40-323ec22ce5a1&redirectUri=https://mptu.ic.libtop.com/mine`
   （注意：`bf6af588-a489-4559-a41f-74826323135a` 是门禁 `doorBack` 用的 clientId，不要用。）
2. 登录成功后重定向回 `mptu.ic.libtop.com`（带 `?ticket=…`）。
3. 前端守卫用 ticket 换会话：`GET /auth/login/code?code=<ticket>` →
   `{accessToken, token: "Bearer <JWT>", user: {permissions, roles, user: {…}}}`。
4. 之后所有请求带 `Authorization: Bearer <JWT>`；会话信息也可用 `GET /auth/info` 校验（返回 `user.user` 为真实用户，auth/info 本身无 token，需保留旧 token）。
5. 前端把 `authorization` 存 sessionStorage；App 端在 WebView `onPageFinished` 后从 sessionStorage 读取该值。

### 主要接口

| 接口 | 方法 | 说明 |
| --- | --- | --- |
| `/api/ic/icAllList?status=1` | GET | 空间列表（静音舱 / 研讨室 / 朗读亭），`reserveruleList[]` 为预约规则 |
| `/api/room/query` | POST | `{"criteria":{"icId":…(,"name":模糊)}, "page":{"page":0,"size":20}}` → `{content,totalElements}` |
| `/api/room/findAllByIc` | POST | `{icId}`，前端选房页备用 |
| `/api/reserve/findAllByTimeRange` | POST | `{"icname","roomName","startDate":"<日期> <HH:mm:ss>","endDate":"<日期> 23:59:59"}` → 数组（直接是已被预约时段） |
| `/api/reserve` | POST | `{"askUserIds":[],"user":{"id"},"room":{"id"},"canRenew":0,"devices":[],"startDate","endDate"}`（"yyyy-MM-dd HH:mm:ss"）；返回带 `message` 视为未成功 |
| `/api/my/reserve/list?page&size&sort=create_time,desc` | GET | 我的预约分页 `{content,totalElements}` |
| `/api/my/reserve` | PUT | 取消：整条预约对象回传，`handlingStatusId` 改 `"4"` |
| `/api/dictDetail?dictName=handling_status` | GET | 状态字典（1 等待审核 / 2 审核通过 / 3 审核不通过 / 4 取消 / 5 审核超时） |
| `/api/dictDetail?dictName=campus` | GET | 校区字典（3 紫霄 / 1 学园中区 / 2 学园北区） |
| `/api/users/findByName?name=&page=0&size=20` | GET | 邀请成员搜索（本次未实现邀请 UI） |

### 预约规则字段（reserverule）

`openTime/closeTime`（开放时段）、`timeunit`（`"2"`=小时、`"3"`=分钟）、`minunit/maxunit`（该单位下的单次时长上下限）、
`minparti/maxparti`（人数上下限）、`minSign`（最少签到人数）、`identlimits`（如 `["学生"]` 字符串）、
`maxReserverDateOfDay`（可约天数，含今天）、`numWeek`（每周次数）、`aheadOfTime`（提前入场分钟）、`lateTime`、`banDuration`。

实测规则（紫霄校区）：

- 静音舱：07:00–22:00，30–120 分钟（30 分钟步长），1–4 人，每周 5 次，可约 7 天。
- 研讨室（教师 / 工作人员）：07:00–21:00，1–4 小时，1–4 人，每周 7 次。
- 研讨室（学生）：07:00–21:00，1–4 小时，3–4 人，至少 3 人签到，每周 4 次。
- App 端按当前用户身份（`identCode`：xs 学生 / js·jzg 教师）优先选匹配的规则。

### 取消条件

`endDate` 未过 且 `handlingStatusId ∈ {1,2}` 才可取消。

## 二、馆藏检索（超星发现，匿名可用）

`POST https://mfindptu.libsp.cn/find/unify/search`，头带 `groupCode: 201421`、`mappingPath: ""`、
`Content-Type: application/json;charset=UTF-8`，无需登录。

请求体为全字段检索（`searchFieldContent`=关键词、`searchField":"keyWord"`、`page` 从 1 起、`rows`），
响应 `data.numFound` + `data.searchResult[]`（`recordId/title/author/publisher/publishYear/isbn/callNo/docName/adstract/physicalCount`…，
部分字段为 null，HTML 片段需去标签）。

批量补充数量：`POST /find/unify/getPItemAndOnShelfCountAndDuxiuImageUrl`，
`{"items":[{"title","isbn","recordId"}]}`（一批 ≤10 条）→ `data["<recordId>"]` 里取
`onShelfCount`（在架）、`eCount`（电子）。失败不影响主结果。

## 三、App 实现边界（如实说明）

- **已按抓包实现**：登录票据换取、auth/info 校验、空间 / 房间 / 占用时段 / 我的预约 / 字典查询、提交预约、取消预约、OPAC 检索与数量补充。
- **未实测**：抓包里只有只读流量，没有任何一次真实提交 / 取消预约的成功样本；提交与取消按前端 JS 还原，首次真机使用需以官方页面为准。
- **未实现**：邀请成员（askUserIds 传空数组）、预约详情页、房间搜索的 `criteria.name` 仅做简单透传。
- **凭据**：token 用 Android Keystore AES-256-GCM 加密存独立 `SharedPreferences`（`ptu_library`），不进全量备份。
