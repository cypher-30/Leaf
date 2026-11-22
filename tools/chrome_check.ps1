# Real-window check of Leaf's own title row (WindowFrame.kt). Launches a Leaf.exe with a scratch data folder, asks the window
# through Windows messages what is under chosen points (no mouse or keyboard input, no screen capture), maximises and restores it
# with window commands, and stops only the Leaf it started. Usage (repo root, no other Leaf running):
#   pwsh -File tools/chrome_check.ps1 [-Exe <path to Leaf.exe>] [-Pdf <file>]
param(
    [string]$Exe = "app-desktop\build\compose\binaries\main\app\Leaf\Leaf.exe",
    [string]$Pdf = "testdata\leaf-test-1-report.pdf"
)
$ErrorActionPreference = "Stop"
Add-Type -TypeDefinition @"
using System; using System.Runtime.InteropServices;
public static class W {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int L, T, R, B; }
  [StructLayout(LayoutKind.Sequential)] public struct POINT { public int X, Y; }
  [StructLayout(LayoutKind.Sequential)] public struct MONITORINFO { public int cb; public RECT mon; public RECT work; public int flags; }
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool ClientToScreen(IntPtr h, ref POINT p);
  [DllImport("user32.dll")] public static extern IntPtr SendMessageW(IntPtr h, int m, IntPtr w, IntPtr l);
  [DllImport("user32.dll")] public static extern bool PostMessageW(IntPtr h, int m, IntPtr w, IntPtr l);
  [DllImport("user32.dll")] public static extern bool IsZoomed(IntPtr h);
  [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr c);
  [DllImport("user32.dll")] public static extern uint GetDpiForWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern IntPtr MonitorFromWindow(IntPtr h, int f);
  [DllImport("user32.dll")] public static extern bool GetMonitorInfoW(IntPtr m, ref MONITORINFO i);
  public static int Hit(IntPtr h, int cx, int cy) {
    POINT p = new POINT { X = cx, Y = cy }; ClientToScreen(h, ref p);
    long l = ((long)(p.Y & 0xFFFF) << 16) | (long)(p.X & 0xFFFF);
    return (int)SendMessageW(h, 0x84, IntPtr.Zero, new IntPtr(l));
  }
}
"@
# Real pixels, like Leaf (otherwise Windows hands this script coordinates scaled down to 100%)
[W]::SetProcessDpiAwarenessContext([IntPtr](-4)) | Out-Null
$running = Get-Process Leaf -ErrorAction SilentlyContinue
if ($running) { Write-Output "A Leaf is already running (the user's own session): close it first."; exit 2 }
$data = Join-Path $env:TEMP ("leaf-chrome-check-" + [guid]::NewGuid()); New-Item -ItemType Directory $data | Out-Null
$log = Join-Path $data "dpi.log"
$env:LEAF_DATA_DIR = $data; $env:LEAF_DPI_LOG = $log
$p = Start-Process (Resolve-Path $Exe) -ArgumentList "`"$((Resolve-Path $Pdf).Path)`"" -PassThru
$fails = 0
function Check($name, $ok, $detail) { if ($ok) { Write-Output "PASS $name $detail" } else { Write-Output "FAIL $name $detail"; $script:fails++ } }
try {
    $h = [IntPtr]::Zero
    for ($i = 0; $i -lt 60 -and $h -eq [IntPtr]::Zero; $i++) {
        Start-Sleep -Milliseconds 500
        $kids = Get-CimInstance Win32_Process -Filter "ParentProcessId=$($p.Id)"
        foreach ($k in @($p.Id) + @($kids | ForEach-Object { $_.ProcessId })) { $w = (Get-Process -Id $k -ErrorAction SilentlyContinue).MainWindowHandle; if ($w -and $w -ne 0) { $h = $w } }
    }
    if ($h -eq [IntPtr]::Zero) { throw "no Leaf window appeared" }
    Start-Sleep -Seconds 8
    Get-Content $log -ErrorAction SilentlyContinue | ForEach-Object { Write-Output "log: $_" }
    $dpi = [W]::GetDpiForWindow($h); $scale = $dpi / 96.0
    function Measure-Window($label) {
        $wr = New-Object W+RECT; $cr = New-Object W+RECT
        [W]::GetWindowRect($h, [ref]$wr) | Out-Null; [W]::GetClientRect($h, [ref]$cr) | Out-Null
        $o = New-Object W+POINT; [W]::ClientToScreen($h, [ref]$o) | Out-Null
        $w = $cr.R; $row = [int](40 * $scale)
        $hits = [ordered]@{
            "empty title row (drag)" = @([W]::Hit($h, [int]($w * 0.6), [int]($row / 2)), 2)
            "Home tab (Leaf's)"      = @([W]::Hit($h, [int](90 * $scale), [int]($row * 0.7)), 1)
            "maximise button"        = @([W]::Hit($h, $w - [int](46 * 1.5 * $scale), [int]($row / 2)), 9)
            "close button (Leaf's)"  = @([W]::Hit($h, $w - [int](20 * $scale), [int]($row / 2)), 1)
            "page area"              = @([W]::Hit($h, [int]($w / 2), [int](300 * $scale)), 1)
        }
        if (-not [W]::IsZoomed($h)) { $hits["top resize edge"] = @([W]::Hit($h, [int]($w / 2), 2), 12) }
        Write-Output "$label : window $($wr.L),$($wr.T) to $($wr.R),$($wr.B); inside starts $($o.X),$($o.Y) size $($cr.R)x$($cr.B); dpi $dpi"
        Check "$label top" ($o.Y - $wr.T -le 1 -or [W]::IsZoomed($h)) "inside starts $($o.Y - $wr.T) px below the window top (no Windows title bar)"
        foreach ($k in $hits.Keys) { $v = $hits[$k]; Check "$label $k" ($v[0] -eq $v[1]) "Windows answered $($v[0]), wanted $($v[1])" }
    }
    Measure-Window "floating"
    [W]::PostMessageW($h, 0x112, [IntPtr]0xF030, [IntPtr]::Zero) | Out-Null; Start-Sleep -Seconds 2
    $mi = New-Object W+MONITORINFO; $mi.cb = 40; [W]::GetMonitorInfoW([W]::MonitorFromWindow($h, 2), [ref]$mi) | Out-Null
    $o = New-Object W+POINT; [W]::ClientToScreen($h, [ref]$o) | Out-Null; $cr = New-Object W+RECT; [W]::GetClientRect($h, [ref]$cr) | Out-Null
    Check "maximised" ([W]::IsZoomed($h)) ""
    Check "maximised inside fits the work area" ($o.Y -ge $mi.work.T -and $o.Y + $cr.B -le $mi.work.B -and $o.X -ge $mi.work.L -and $o.X + $cr.R -le $mi.work.R) "inside $($o.X),$($o.Y) $($cr.R)x$($cr.B); work area $($mi.work.L),$($mi.work.T) to $($mi.work.R),$($mi.work.B) (taskbar stays visible)"
    Measure-Window "maximised"
    [W]::PostMessageW($h, 0x112, [IntPtr]0xF120, [IntPtr]::Zero) | Out-Null; Start-Sleep -Seconds 2
    Check "restored" (-not [W]::IsZoomed($h)) ""
} finally {
    taskkill /PID $p.Id /T /F | Out-Null
    Remove-Item -Recurse -Force $data -ErrorAction SilentlyContinue
}
Write-Output "chrome check: $fails failed"
exit $fails
