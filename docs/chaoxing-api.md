# 学习通（超星）接口接入说明

本文件记录 `net/ChaoxingClient.kt` + `net/ChaoxingParser.kt` 实际使用的接口，以及 2026-12-17 用真实账号（莆田学院 fid=2187）的实测结果。
所有端点均直连超星服务器，不经过任何第三方中转。

> 旧版文档里写的 `GET passport2.chaoxing.com/api/login?schoolid=&name=&pwd=` 已废弃：
> 用真实账号实测该接口一律返回 `{"result":false,"errorMsg":"用户名或密码错误"}`（明文与 AES 形态都一样）。
> 现行有效登录是网页版的 `fanyalogin` 表单流程，见下。

## 1. 登录（fanyalogin）

```
① GET  https://passport2.chaoxing.com/login?fid=<fid>&refer=https%3A%2F%2Fi.chaoxing.com
        取 JSESSIONID / route 会话
② POST https://passport2.chaoxing.com/fanyalogin        （application/x-www-form-urlencoded）
   Referer: https://passport2.chaoxing.com/login?fid=<fid>&refer=https%3A%2F%2Fi.chaoxing.com
   X-Requested-With: XMLHttpRequest
   Origin: https://passport2.chaoxing.com

   fid=<fid>
   uname=<Base64(AES-128-CBC(uname))>
   password=<Base64(AES-128-CBC(password))>
   refer=https%3A%2F%2Fi.chaoxing.com
   t=true
   forbidotherlogin=0
   validate=
   doubleFactorLogin=0
   independentId=0
   independentNameId=0
```

**AES 细节**（来自 passport2 登录页 `login.js`，客户端实现见 `CxAes`）：

| 项 | 值 |
| --- | --- |
| 算法 | AES-128-CBC / PKCS7 |
| key | 16 字节 ASCII `u2oh6Vu^HWe4_AES` |
| iv | 与 key 相同（16 字节 ASCII `u2oh6Vu^HWe4_AES`） |
| 输出 | 标准 Base64（NO_WRAP） |
| 加密对象 | 账号（学号或手机号）与密码，分别加密 |

成功（实测 `fid=2187, uname=138****0000`）：

```json
{"url":"https%3A%2F%2Fi.chaoxing.com","status":true}
```

响应头下发一组 Domain=`.chaoxing.com` 的 Cookie：`fid,_uid,_d,UID,vc3,uf,cx_p_token,p_auth_token,xxtenc,DSSTASH_LOG`。

失败（实测同一账号错误密码，HTTP 200）：

```json
{"msg2":"用户名或密码错误","status":false}
```

客户端先判 `status`；失败时取 `msg2` 回显到界面。登录成功后再校验一次会话（见第 2 节），
确认拿到的 Cookie 真的能访问业务域，避免「登录成功但会话没生效」的假成功。

登录后客户端追加一次（失败不阻断）：

```
GET https://passport2.chaoxing.com/api/cookies?fid=<fid>
```

2026-12-17 实测该地址已返回 404；会话靠 fanyalogin 直接下发的 `.chaoxing.com` Cookie 生效，此调用可以忽略。

## 2. 会话校验

```
GET https://mooc1-api.chaoxing.com/mycourse/studentcourse      （关闭自动跳转）
```

| 状态 | 实测 |
| --- | --- |
| 已登录 | HTTP 302 → `http://i.mooc.chaoxing.com/space/index.shtml?ename=zne_kc_icon&burl=http://passport2.chaoxing.com/mooc.jsp?...`；或 HTTP 200 |
| 未登录 | HTTP 302 → `https://passport2.chaoxing.com/login?refer=...` |

判定规则：2xx 有效；3xx 时解析 `Location` 的主机名，**主机不是 `passport2.chaoxing.com`** 即有效。
（注意已登录的跳转串里 `burl=` 参数也含 `passport2.chaoxing.com`，不能按字符串包含判断。）

## 3. 课程列表

```
GET https://mooc2-ans.chaoxing.com/mooc2-ans/visit/courses/list
```

返回服务端渲染的课程卡片，一张卡片一个 `<li>`：

```html
<li class="course clearfix catalog_0 learnCourse stu_158653499" id="c_204653815">
  <div class="course-cover">
    <input type="hidden" class="clazzId" name="clazzId" value="158653499"/>
    <input type="hidden" class="courseId" name="courseId" value="204653815"/>
  </div>
  <div class="course-info">
    <h3 class="inlineBlock"><a class="color1" href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=204653815&clazzid=158653499&cpi=566121204&ismooc2=1">
      <span class="course-name overHidden2" title="实验室安全">实验室安全</span></a></h3>
    <p class="line2 color3" title="王彬&nbsp;沈志娟&nbsp;谢宇亮…">王彬&nbsp;沈志娟&nbsp;谢宇亮…</p>
  </div>
</li>
```

解析规则（`parseCourses`）：
- 按 `<li` 切块，只看含 `course-name` 的块，块内取 `class="courseId"` / `class="clazzId"` 的隐藏 input 值；
- 课程名取 `class="course-name"` 的 `title` 属性，其次块内第一个 `title`，最后退化为 `课程 <courseId>`；
- 教师取 `class="line2 color3"` 的 `title`；
- 没有 `<li>` 包裹的旧页面走原 href 扫描兜底（`courseid`/`clazzid` 参数顺序无关）。

实测该账号返回 14 门课，含已结课课程（如「奶龙学」无 courseid，自动跳过）：

```
实验室安全 204653815/158653499        体育(一) 267041913/157118289
大学生生命教育与应急救护 218926780/155369527   工程实训A 267614538/156044245
工程制图 256536947/155507229          专业导论 267396741/155488459
大学体育部 201517154/155079723        职业生涯规划 267182866/154930591
程序设计基础 267031779/154526935      大学英语(一) 267024666/154660368
形势与政策（一） 267073329/154631637   中国近现代史纲要 267036465/154574959
高等数学A(一) 220210084/154531199      计算机基础与人工智能应用 261221064/154335030
```

## 4. 作业

```
GET https://mooc1-api.chaoxing.com/phone/moocAnalysis/workList?courseId=<id>&classId=<id>
```

返回 HTML（`<dl class="worksList">`），一条作业一个 `<dt>`：

```html
<dt class="clearfix" data="/work/phone/task-work?taskrefId=59406347&amp;courseId=267024666&amp;classId=154660368&amp;enc_task=8ea0…" status="1">
  <div class="fl workLeft">
    <h3>  B1U5A Preview Questuons</h3>
    <p>2026-12-10</p>
  </div>
  <span class="fr workRight doWOrk" style="margin-top:7px;"><b>做作业</b></span>
</dt>
```

| status | 含义 | 处理 |
| --- | --- | --- |
| 1 | 做作业（**未提交**） | `submitted=false`；列表 `<p>` 只是发布/显示日期，不是截止时间 |
| 3 | 待批阅（已提交） | `submitted=true`；`dueAt` 取列表日期 |
| 4 | 完成（已提交，有分） | `submitted=true`；分数取 `workRight` 文本（如 `100.0`） |

标题先 `clean` 掉内嵌标签（如 `<span style="color:#FF9933;">[互评]</span>` 保留为 `[互评]` 前缀）。

**真实截止时间**只在详情页里，未提交项逐条再发一次：

```
GET https://mooc1-api.chaoxing.com/work/phone/task-work?taskrefId=<id>&courseId=<id>&classId=<id>&enc_task=<hex>
```

页面里两种写法都取（`parseWorkDeadline`）：

```html
<span aria-label="截止时间2027年03月06日14时41分55秒"></span>
<h4 aria-hidden="true">截止时间：2027-03-06 14:41</h4>
```

- `aria-label` 优先，含秒，年份完整时直接用；无年份（如「12月17日23时32分04秒」）按当前年，若比当前时间晚半年以上回退一年；
- 纯文本 `截止时间：yyyy-MM-dd HH:mm` 作兜底。
- 单次同步最多补 16 条详情（`MAX_DETAIL_FETCH`），按课程顺序取；取不到就保持 `dueAt=0`（界面显示「截止时间未公布」），不编造。

实测该账号：14 门课共 55 条作业，其中 **7 条未提交**（高等数学A(一) 1 条、大学英语(一) 6 条），48 条已提交/已批阅；
未提交项的详情页截止时间全部取到，例如：

| 课程 | 作业 | 详情页截止时间 |
| --- | --- | --- |
| 高等数学A(一) | [互评] 广义积分 | 2026-12-17 23:32:04 |
| 大学英语(一) | B1U3 Preview | 2027-01-26 14:35:13 |
| 大学英语(一) | Unit 5 阅读理解 | 2027-01-26 16:29:46 |
| 大学英语(一) | B1U5A Preview Questuons | 2027-03-06 14:41:55 |

JSON / 旧 `<a href="…workId=…">` 锚点路径保留作兼容兜底。

## 5. 考试

```
GET https://mooc1-api.chaoxing.com/phone/moocAnalysis/examList?courseId=<id>&classId=<id>
```

返回 HTML 表格，一行一个考试任务：

```html
<tr data="/exam/phone/task-exam?taskrefId=10924667&courseId=267024666&classId=154660368&from=examlist" title="U1A" status="4">
  <td class="ltd texthidden">U1A</td><td>60.0</td><td class="green">完成</td>
</tr>
<tr data="/exam/phone/task-exam?taskrefId=10869730&…" title="第一单元测验卷（一）" status="3">
  <td class="ltd texthidden">第一单元测验卷（一）</td><td>---</td><td>待批阅</td>
</tr>
```

实测该账号 14 门课全部考试任务：`status=4` 完成（有分）与 `status=3` 待批阅两种，**都是已交卷的线上任务**，
列表里没有开考时间、没有考场，也没有「未开始 / 进行中」的待考条目。因此 HTML 路径不产出待考考试，
避免把已完成的章节测验塞进考试日程制造假倒计时；旧 JSON 带明确 `startTime` 的路径保留兼容。

详情页 `exam-ans/exam/phone/task-exam?...` 会 302 到 `exam-ans/exam/phone/look?...`，内容是「交卷成功 / 领取时间 / 提交时间 / 考试用时」，同样没有未来开考时间。

## 6. 时间解析

`ChaoxingParser.parseTime` 依次尝试：

| 形态 | 处理 |
| --- | --- |
| 10 位数字串 | 当作秒级时间戳 ×1000 |
| 13 位数字串 | 当作毫秒时间戳 |
| 大于 1e9 的浮点 | ×1000 取整 |
| `2026-12-20 23:59:00` / `2026-12-20 23:59` / `2026-12-20` | `SimpleDateFormat`（10 种格式，含 `/`、`.`、`T` 分隔与 `MM-dd HH:mm`） |
| `null` / `0` / `待定` | 返回 0 |

另有 `parseCnDateTime` 专解 `2027年03月06日14时41分55秒` / `12月17日23时32分04秒`。

## 7. 落库映射

| 学习通字段 | 本地字段 |
| --- | --- |
| 课程名 | `Assignment.subject` |
| 作业标题 / 状态 / 截止 | `Assignment(title, submitted, dueAt, source="学习通")`，ID 前缀 `cxw` |
| 考试名 / 开始 / 结束 / 教室 | `Exam(name, date, start, end, room, method="超星考试")`，ID 前缀 `cxe` |

同步为「先删旧 `cx*` 条目再写入」，用户手动添加的作业（ID 前缀 `a`）与手动录入的考试不受影响。
写入后自动调用 `ReminderScheduler.rescheduleAll`：未提交且 `dueAt > now` 的作业，到期前 1 小时通知；
已提交（`submitted=true`）的不会排提醒。学习通面板按「待做在前、按截止时间升序」显示。

## 8. 验证记录（2026-12-17）

| 项目 | 方法 | 结果 |
| --- | --- | --- |
| fanyalogin 成功 | 脚本 + App 内登录 | `{"url":"https%3A%2F%2Fi.chaoxing.com","status":true}`，下发 10 个 `.chaoxing.com` Cookie |
| fanyalogin 失败 | 同账号错误密码 | `{"msg2":"用户名或密码错误","status":false}` |
| 会话校验 | `mycourse/studentcourse` 带 Cookie | 302 → `i.mooc.chaoxing.com/space/index.shtml…`，判定有效 |
| 课程列表 | `visit/courses/list` | 解析出 14 门真实课程（名称、courseId、classId） |
| 作业列表 | 14 门课 `workList` | 55 条，7 条 `status=1` 未提交、其余 3/4 已提交 |
| 作业截止时间 | 7 条未提交进详情页 | 7 条全部取到真实截止时间（见上表） |
| 考试列表 | 14 门课 `examList` | 19 条全部为 status 3/4 已交卷，不产出待考 |
| 单元测试 | `ChaoxingProtocolTest` 12 用例 | 全过（真实课程卡片 / 真实 `<dt>` 作业 / 截止时间 aria 与纯文本 / 无年份跨年 / 真实 `<tr>` 考试不产出待考 / 旧 JSON·锚点兼容 / 时间解析） |
| 端到端 | 模拟器安装 debug APK，登录 138****0000 | 界面显示「已登录 · fid 2187 · 上次同步 12-17 09:22」、课程 14 门、作业 55 项；「学习」页统计未交 7 项、待考 0 场，按课程聚合 高等数学A(一) 1 未交 / 大学英语(一) 6 未交 |

截图：`tools/reverse/out/cx_screen_7.png`（账号页同步结果）、`cx_screen_9.png`（学习页统计）。

单元测试命令：

```bat
$env:GRADLE_USER_HOME='C:\Users\just--Bin\.gradle'
.\gradlew.bat :app:testDebugUnitTest --console=plain --offline
```

当前结果：`ChaoxingProtocolTest` 12 / `CoreLogicTest` 7 / `WanxiaoProtocolTest` 6，失败 0。

## 9. 已知边界

- 学校若开启图形验证码 / 扫码登录，`fanyalogin` 会返回 `status:false`，此时走网页模式：
  WebView 登录后把 `CookieManager.getCookie("https://i.chaoxing.com")` 导入客户端
  （`ChaoxingClient.importCookieHeader`），再点同步。
- 考试列表接口只暴露已交卷的线上任务，没有未来开考时间；真正的线下考试时间需要用户手动添加或从教务导入。
- 未提交作业的截止时间依赖逐条详情页请求，上限 16 条/次；超出的条目显示「截止时间未公布」。
- 同步上限默认 24 门课；单课程失败只记录到 `errors`，不影响其它课程。
- fid（学校 ID）不提供自动查询接口，由用户从网页版登录页 `schoolid=` 取值，客户端会记住。
