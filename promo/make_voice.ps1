# PTU · 宣传片旁白生成（Windows SAPI 中文语音，输出 44.1 kHz / 16-bit / 单声道 WAV）
# 用法： powershell -ExecutionPolicy Bypass -File promo\make_voice.ps1
# 产物： promo\voice\s1.wav … s6.wav（每段对应一个分镜，时长会被 make_video.py 自动读取并用于排时间线）
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$outDir = Join-Path $root "promo\voice"
New-Item -ItemType Directory -Force $outDir | Out-Null

$lines = @(
  "PTU，莆田学院学生的校园生活一站式应用。课表、作业、快递、水电、校园网，一个应用全部装下。",
  "正方教务课表与考试自动同步，单双周、散周、空教室一眼看清。学习通作业截止时间本地缓存，增量刷新，不再错过每一次提交。",
  "快递一百短信登录，一次同步淘宝、拼多多、京东、顺丰全平台包裹。物流轨迹自动判断到达驿站，取件码直接亮屏出示。",
  "完美校园智能水电，电费水费剩余一目了然。校园网自动认证，连上无线网，后台守护自动完成登录。",
  "后台周期同步，前台实时刷新，六款桌面小组件，五套精美皮肤，头像、昵称、壁纸都能自定义。",
  "PTU，让校园生活更简单。"
)

Add-Type -AssemblyName System.Speech
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(44100, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$i = 0
foreach ($t in $lines) {
  $i++
  $s = New-Object System.Speech.Synthesis.SpeechSynthesizer
  $s.SelectVoice("Microsoft Huihui Desktop")   # 系统自带 zh-CN 语音；没有则安装「中文(简体)语音」语言包
  $s.Rate = 1                                   # 语速 -10..10，旁白略快
  $s.Volume = 100
  $out = Join-Path $outDir ("s{0}.wav" -f $i)
  $s.SetOutputToWaveFile($out, $fmt)
  $s.Speak($t)
  $s.Dispose()
  Write-Host ("voice s{0}.wav  {1} chars" -f $i, $t.Length)
}
Write-Host "DONE -> $outDir"
