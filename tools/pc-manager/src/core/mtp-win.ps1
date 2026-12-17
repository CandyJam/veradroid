# VeraDroid 电脑助手：Windows 上通过 Shell.Application（资源管理器同一套 WPD 接口，系统自带，不用装驱动）读写 MTP 模式的 Kindle。
# 用法：powershell -NoProfile -STA -ExecutionPolicy Bypass -File mtp-win.ps1 <base64(JSON 请求)>
# 请求：{cmd: scan|info|ls|get|put|rm|mkdir|rename, dev: 设备名, path, dir, local, size, name}
# 输出：最后一行一个 JSON。路径是 Kindle 存储根目录下的相对路径，用 / 分隔。
param([string]$b64)
$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }

function Out($o) { [Console]::Out.WriteLine((ConvertTo-Json -InputObject $o -Compress -Depth 6)); exit 0 }
function Fail($code, $msg) { Out @{ ok = $false; error = $code; msg = $msg } }

try { $req = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b64)) | ConvertFrom-Json } catch { Fail 'usage' 'bad request' }
$shell = New-Object -ComObject Shell.Application
$F_SILENT = 4 + 16 + 512 + 1024   # 不显示进度、全部“是”、不确认建目录、出错不弹窗

function ItemName($i) {
  $n = $null
  try { $n = $i.ExtendedProperty('System.FileName') } catch { }
  if ([string]::IsNullOrEmpty($n)) { $n = $i.Name }
  return [string]$n
}
function ItemSize($i) {
  $s = $null
  try { $s = $i.ExtendedProperty('System.Size') } catch { }
  if ($s -eq $null) { try { $s = $i.Size } catch { } }
  if ($s -eq $null) { return 0 }
  return [int64]$s
}
function Kindles {
  $pc = $shell.Namespace(17)
  $list = @()
  foreach ($i in $pc.Items()) {
    $p = [string]$i.Path
    if ($i.IsFileSystem) { continue }
    if ($p -match 'vid_1949' -or $i.Name -match 'Kindle') {
      $serial = ''
      if ($p -match 'vid_1949&pid_[0-9a-f]{4}#([^#]+)#') { $serial = $Matches[1].ToUpper() }
      $list += [pscustomobject]@{ item = $i; name = [string]$i.Name; serial = $serial; path = $p }
    }
  }
  return $list
}
function DeviceItem {
  $all = @(Kindles)
  if ($all.Count -eq 0) { Fail 'nodevice' 'no kindle' }
  foreach ($k in $all) { if ($k.name -eq $req.dev) { return $k.item } }
  return $all[0].item
}
function StorageItem {
  # 自测：VDPC_PS_FAKEROOT=<普通文件夹> 时把它当成 Kindle 存储（同样走 Shell.Application，用来测速度和逻辑）
  if ($env:VDPC_PS_FAKEROOT) { return $shell.Namespace($env:VDPC_PS_FAKEROOT).Self }
  $d = DeviceItem
  $f = $d.GetFolder
  if ($f -eq $null) { Fail 'nostorage' 'cannot open device' }
  $items = @($f.Items())
  if ($items.Count -eq 0) { Fail 'nostorage' 'no storage (locked?)' }
  return $items[0]
}
# 显示名（$i.Name，很快）可能不带扩展名；只对显示名对得上的项再读真实文件名（ExtendedProperty，MTP 上每次都要和设备通信，慢）
function Child($folder, $name) {
  $stem = [IO.Path]::GetFileNameWithoutExtension($name)
  $cand = New-Object System.Collections.ArrayList
  foreach ($i in $folder.Items()) {
    $dn = [string]$i.Name
    if ($dn -ieq $name -or $dn -ieq $stem) { [void]$cand.Add($i) }
  }
  foreach ($i in $cand) { if ((ItemName $i) -ceq $name) { return $i } }
  foreach ($i in $cand) { if ((ItemName $i) -ieq $name) { return $i } }
  # 显示名对不上（个别设备显示名和文件名不同）：目录不大时退回逐个读真实文件名（大目录逐个读太慢，就是“一直读取信息中”的原因）
  $all = $folder.Items()
  if ($all.Count -gt 300) { return $null }
  foreach ($i in $all) { if ((ItemName $i) -ieq $name) { return $i } }
  return $null
}
# 快速列目录：只要名字和是不是文件夹。显示名带“.”就直接用，不带的（可能藏了扩展名）才读真实文件名
function FastList($folder) {
  $out = New-Object System.Collections.ArrayList
  foreach ($i in $folder.Items()) {
    $dn = [string]$i.Name
    $isDir = [bool]$i.IsFolder
    if (-not $isDir -and $dn.IndexOf('.') -lt 0) { $dn = ItemName $i }
    [void]$out.Add(@{ name = $dn; folder = $isDir })
  }
  return ,$out
}
# 把设备上的一个文件拷到本地 local；最多等 waitMs（拷不出来就放弃，别一直等）
function CopyOut($it, $local, $waitMs) {
  $name = ItemName $it
  $size = ItemSize $it
  $t = TempDir
  $shell.Namespace($t).CopyHere($it, $F_SILENT)
  $ok = $false
  $deadline = (Get-Date).AddMilliseconds($waitMs)
  while ((Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds 150
    $f = Get-ChildItem -LiteralPath $t -File -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($f -ne $null -and ($size -le 0 -or $f.Length -ge $size)) {
      try { $s = [IO.File]::Open($f.FullName, 'Open', 'Read', 'None'); $s.Close(); Move-Item -LiteralPath $f.FullName -Destination $local -Force; $ok = $true; break } catch { }
    }
  }
  try { Remove-Item -LiteralPath $t -Recurse -Force } catch { }
  return $ok
}
function Segs($p) { return @(([string]$p).Split('/') | Where-Object { $_ -ne '' -and $_ -ne '.' }) }
# 返回 FolderItem；mk = 沿途建文件夹
function Resolve($p, $mk) {
  $cur = StorageItem
  foreach ($s in (Segs $p)) {
    $folder = $cur.GetFolder
    if ($folder -eq $null) { return $null }
    $next = Child $folder $s
    if ($next -eq $null) {
      if (-not $mk) { return $null }
      $folder.NewFolder($s)
      for ($k = 0; $k -lt 50 -and $next -eq $null; $k++) { Start-Sleep -Milliseconds 200; $next = Child $folder $s }
      if ($next -eq $null) { Fail 'io' "mkdir failed: $s" }
    }
    $cur = $next
  }
  return $cur
}
function TempDir {
  $d = Join-Path ([IO.Path]::GetTempPath()) ('vdpc-' + [guid]::NewGuid().ToString('N'))
  New-Item -ItemType Directory -Path $d | Out-Null
  return $d
}
function RemoveItem($parentFolder, $item) {
  # 直接删除在 MTP 上会弹确认框：移到临时文件夹再删本地副本
  $name = ItemName $item
  $t = TempDir
  $shell.Namespace($t).MoveHere($item, $F_SILENT)
  for ($k = 0; $k -lt 600; $k++) { Start-Sleep -Milliseconds 300; if ((Child $parentFolder $name) -eq $null) { break } }
  Start-Sleep -Milliseconds 500
  try { Remove-Item -LiteralPath $t -Recurse -Force } catch { }
  if ((Child $parentFolder $name) -ne $null) { Fail 'io' 'delete failed' }
}

switch ($req.cmd) {
  'scan' {
    $devs = @()
    foreach ($k in @(Kindles)) { $devs += @{ name = $k.name; serial = $k.serial; path = $k.path } }
    $pnp = @()
    try { $pnp = @(Get-CimInstance Win32_PnPEntity -Filter "DeviceID LIKE 'USB\\VID_1949%'" | ForEach-Object { @{ id = [string]$_.DeviceID; name = [string]$_.Name } }) } catch { }
    Out @{ ok = $true; devices = $devs; pnp = $pnp }
  }
  'info' {
    $st = StorageItem
    $free = $null; $total = $null
    try { $free = [int64]$st.ExtendedProperty('System.FreeSpace') } catch { }
    try { $total = [int64]$st.ExtendedProperty('System.Capacity') } catch { }
    Out @{ ok = $true; storage = [string]$st.Name; free = $free; total = $total }
  }
  'probe' {
    # 一次读完首页要的东西：根目录、documents 的名字、几个小文件、剩余空间（省掉十来次 PowerShell 启动）
    $st = StorageItem
    $free = $null; $total = $null
    try { $free = [int64]$st.ExtendedProperty('System.FreeSpace') } catch { }
    try { $total = [int64]$st.ExtendedProperty('System.Capacity') } catch { }
    $rf = $st.GetFolder
    if ($rf -eq $null) { Fail 'nostorage' 'cannot open storage' }
    $root = FastList $rf
    $docs = $null
    $d = Child $rf 'documents'
    if ($d -ne $null -and $d.IsFolder) { $docs = FastList $d.GetFolder }
    $files = @{}
    foreach ($p in @($req.files)) {
      if ([string]::IsNullOrEmpty($p)) { continue }
      $it = Resolve $p $false
      if ($it -eq $null -or $it.IsFolder) { continue }
      if ((ItemSize $it) -gt 1048576) { continue }
      $t = Join-Path ([IO.Path]::GetTempPath()) ('vdpc-' + [guid]::NewGuid().ToString('N') + '.bin')
      if (CopyOut $it $t 15000) { $files[$p] = [Convert]::ToBase64String([IO.File]::ReadAllBytes($t)); try { Remove-Item -LiteralPath $t -Force } catch { } }
    }
    Out @{ ok = $true; free = $free; total = $total; root = $root; docs = $docs; files = $files }
  }
  'ls' {
    $it = Resolve $req.path $false
    if ($it -eq $null -or -not $it.IsFolder) { Fail 'notfound' 'not found' }
    if ($req.fast) { Out @{ ok = $true; items = (FastList $it.GetFolder) } }
    $items = New-Object System.Collections.ArrayList
    foreach ($i in $it.GetFolder.Items()) {
      $mt = 0
      try { $mt = [DateTimeOffset]::new([datetime]$i.ModifyDate).ToUnixTimeSeconds() } catch { }
      [void]$items.Add(@{ name = (ItemName $i); size = (ItemSize $i); folder = [bool]$i.IsFolder; mtime = $mt })
    }
    Out @{ ok = $true; items = $items }
  }
  'get' {
    $it = Resolve $req.path $false
    if ($it -eq $null -or $it.IsFolder) { Fail 'notfound' 'not found' }
    $sz = ItemSize $it
    $wait = 20000 + [int64]($sz / 2000)   # 20 秒起，按约 2 MB/s 加时间
    if ($req.waitMs) { $wait = [int64]$req.waitMs }
    if (-not (CopyOut $it $req.local $wait)) { Fail 'io' 'copy from device timed out' }
    Out @{ ok = $true }
  }
  'put' {
    $dir = Resolve $req.dir $true
    if ($dir -eq $null -or -not $dir.IsFolder) { Fail 'io' 'target folder' }
    $folder = $dir.GetFolder
    $name = [IO.Path]::GetFileName($req.local)
    $old = Child $folder $name
    if ($old -ne $null) { RemoveItem $folder $old }
    $folder.CopyHere($req.local, $F_SILENT)
    $want = [int64]$req.size
    $limit = [int](600 + $want / 200000)   # 0.2 秒一次；按 1 MB/s 估再加 2 分钟
    $last = -1; $same = 0
    for ($k = 0; $k -lt $limit; $k++) {
      Start-Sleep -Milliseconds 200
      $n = Child $folder $name
      if ($n -ne $null) {
        $sz = ItemSize $n
        if ($sz -ge $want) {
          if ($sz -eq $last) { $same++ } else { $same = 0 }; $last = $sz
          if ($same -ge 3) {
            # MTP 先发文件信息（大小）再传数据：显示出完整大小不代表传完了。CopyHere 在本进程的后台线程里跑，
            # 进程退出会把传输掐断，所以按 4 MB/s 估算再多等一会儿（至少 3 秒）
            Start-Sleep -Milliseconds ([int][Math]::Max(3000, $want / 4194.304))
            Out @{ ok = $true }
          }
        }
      }
    }
    Fail 'io' 'copy to device timed out'
  }
  'rm' {
    $segs = Segs $req.path
    if ($segs.Count -eq 0) { Fail 'usage' 'root' }
    $parentPath = ($segs[0..($segs.Count - 2)] -join '/')
    if ($segs.Count -eq 1) { $parentPath = '' }
    $parent = Resolve $parentPath $false
    if ($parent -eq $null) { Fail 'notfound' 'not found' }
    $it = Child $parent.GetFolder $segs[-1]
    if ($it -eq $null) { Fail 'notfound' 'not found' }
    RemoveItem $parent.GetFolder $it
    Out @{ ok = $true }
  }
  'mkdir' {
    $it = Resolve $req.path $true
    Out @{ ok = ($it -ne $null) }
  }
  'rename' {
    $it = Resolve $req.path $false
    if ($it -eq $null) { Fail 'notfound' 'not found' }
    try { $it.Name = $req.name } catch { Fail 'io' 'rename failed' }
    Out @{ ok = $true }
  }
  default { Fail 'usage' 'unknown cmd' }
}
