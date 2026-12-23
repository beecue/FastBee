@echo off
setlocal EnableExtensions DisableDelayedExpansion
set "FB_SCRIPT=%~f0"
set "FB_MODE=release"
set "FB_ACTION=%~1"
if not "%~2"=="" exit /b 2
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -NonInteractive -Command "$s=[IO.File]::ReadAllText($env:FB_SCRIPT); & ([scriptblock]::Create($s.Substring($s.LastIndexOf('# FASTBEE_PS'))))"
exit /b %errorlevel%

# FASTBEE_PS
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Resolve-Action($mode, $choice) {
    if ($mode -eq 'dev') {
        if ($choice) { throw '开发入口不接受管理命令' }
        return 'start'
    }
    switch ($choice) {
        '1' { return 'start' }
        '2' { return 'stop' }
        '3' { return 'restart' }
        '4' { return 'status' }
        '5' { return 'exit' }
        { $_ -in 'start','stop','restart','status' } { return $_ }
        default { throw '无效操作' }
    }
}

function Get-Layout($scriptPath, $mode, $javaHome) {
    if ($javaHome -notmatch '^[A-Za-z]:\\') { throw 'JAVA_HOME 需要指向本机 Java 21 目录' }
    $dir = [IO.Path]::GetDirectoryName([IO.Path]::GetFullPath($scriptPath))
    $bin = 'bin\javaw.exe'
    $options = '-Dname=fastbee-admin.jar -Duser.timezone=Asia/Shanghai -Xms512m -Xmx1024m -XX:MetaspaceSize=128m -XX:MaxMetaspaceSize=512m -XX:+HeapDumpOnOutOfMemoryError -Xlog:gc -XX:NewRatio=1 -XX:SurvivorRatio=30 -XX:+UseParallelGC'
    if ($mode -eq 'dev') {
        $dir = [IO.Path]::Combine($dir, 'fastbee-admin\target')
        $bin = 'bin\java.exe'
        $options = '-Xms256m -Xmx1024m -XX:MetaspaceSize=128m -XX:MaxMetaspaceSize=512m'
    }
    return @{
        Directory = $dir
        Jar = [IO.Path]::Combine($dir, 'fastbee-admin.jar')
        Java = [IO.Path]::GetFullPath([IO.Path]::Combine($javaHome, $bin))
        Release = [IO.Path]::Combine($javaHome, 'release')
        State = [IO.Path]::Combine($dir, '.fastbee-admin.state.json')
        Options = $options
        Dev = ($mode -eq 'dev')
    }
}

function Test-Layout($cfg) {
    foreach ($file in $cfg.Jar, $cfg.Java, $cfg.Release) {
        if (![IO.File]::Exists($file) -or ([IO.File]::GetAttributes($file) -band [IO.FileAttributes]::ReparsePoint)) {
            throw "找不到普通文件 $file"
        }
    }
    $package = [IO.File]::OpenRead($cfg.Jar)
    $package.Dispose()
    if ([IO.File]::ReadAllText($cfg.Release) -notmatch '(?m)^JAVA_VERSION="21[.+"]') {
        throw 'JAVA_HOME 需要指向 Java 21'
    }
    if ([IO.File]::Exists($cfg.State) -and ([IO.File]::GetAttributes($cfg.State) -band [IO.FileAttributes]::ReparsePoint)) {
        throw '拒绝状态文件链接'
    }
}

function Get-Arguments($cfg, $token) {
    return $cfg.Options + ' -Dfastbee.instance=' + $token + ' -jar "' + $cfg.Jar + '"'
}

function Get-JavaRecords {
    foreach ($item in Get-CimInstance -ClassName Win32_Process -OperationTimeoutSec 10 -Filter "Name='java.exe' OR Name='javaw.exe'") {
        if (!$item.CommandLine -or !$item.ExecutablePath) { throw '无法核实 Java 命令行和路径' }
        [pscustomobject]@{
            Number = $item.ProcessId
            Exe = $item.ExecutablePath
            Args = [FastBeeNative]::Split($item.CommandLine)
        }
    }
}

function Get-Birth($number) {
    $proc = [Diagnostics.Process]::GetProcessById($number)
    try { return $proc.StartTime.ToUniversalTime().Ticks.ToString() }
    finally { $proc.Dispose() }
}

function Find-Instance($cfg, $state) {
    $found = @()
    foreach ($item in Get-JavaRecords) {
        $pos = [Array]::IndexOf($item.Args, '-jar')
        if ($pos -lt 0) {
            if ($item.Args -match '^@') { throw '无法确认参数文件中的 Java 入口' }
            continue
        }
        $file = $item.Args[$pos + 1]
        if ([IO.Path]::GetFileName($file) -ine 'fastbee-admin.jar') { continue }
        # CIM 不提供工作目录。相同包名的相对路径不能安全排除。
        if ($file -notmatch '^(?:[A-Za-z]:[\\/]|\\\\)') { throw '同名相对路径无法判定归属' }
        if ([IO.Path]::GetFullPath($file) -ieq $cfg.Jar) { $found += $item }
    }
    if (!$found.Count -and $null -eq $state) { return $null }
    if ($found.Count -ne 1 -or $null -eq $state) { throw '实例数或归属不明' }
    $item = $found[0]
    if ($state.Token -cnotmatch '^[a-f0-9]{32}$' -or $item.Number -ne $state.Number -or
        $item.Exe -ine $cfg.Java -or (Get-Birth $item.Number) -cne $state.Birth) {
        throw '实例身份不符'
    }
    $expected = @($cfg.Java) + @($cfg.Options.Split(' ')) + @(('-Dfastbee.instance=' + $state.Token), '-jar', $cfg.Jar)
    if ($item.Args.Count -ne $expected.Count) { throw '实例参数数目不符' }
    for ($i = 0; $i -lt $expected.Count; $i++) {
        if ($item.Args[$i] -cne $expected[$i]) { throw '实例参数不符' }
    }
    return $item.Number
}

function Stop-Instance($cfg, $state, $number) {
    $proc = [Diagnostics.Process]::GetProcessById($number)
    try {
        # 固定进程句柄，再复核创建时刻和唯一命令行，禁止按 PID 二次打开并终止。
        $handle = $proc.Handle
        if ($proc.StartTime.ToUniversalTime().Ticks.ToString() -cne $state.Birth -or
            (Find-Instance $cfg $state) -ne $number) { throw '停止前实例已变化' }
        if (![FastBeeNative]::TerminateProcess($handle, 1)) { throw '终止失败' }
        if (!$proc.WaitForExit(30000)) { throw '停止超时' }
    } finally { $proc.Dispose() }
}

function Start-Java($cfg, $arguments) {
    $info = New-Object Diagnostics.ProcessStartInfo
    $info.UseShellExecute = $false
    $info.WorkingDirectory = $cfg.Directory
    $info.FileName = $cfg.Java
    $info.Arguments = $arguments
    return [Diagnostics.Process]::Start($info)
}

function Invoke-Action($cfg, $action) {
    $state = $null
    if ([IO.File]::Exists($cfg.State)) {
        $state = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText($cfg.State))
        if ($null -eq $state) { throw '实例记录无效' }
    }
    $number = Find-Instance $cfg $state
    if ($action -eq 'status') {
        if (!$number) { Write-Host '未运行'; return 3 }
        Write-Host '进程存在，未检查应用就绪'
        return 0
    }
    if ($action -in 'stop','restart') {
        if (!$number) { Write-Host '未运行'; return 3 }
        Stop-Instance $cfg $state $number
        [IO.File]::Delete($cfg.State)
        $state = $null
        Write-Host '原进程已退出'
        if ($action -eq 'stop') { return 0 }
        Test-Layout $cfg
    }
    if ($action -notin 'start','restart' -or (Find-Instance $cfg $state)) { throw '无效操作或已运行' }
    $token = [guid]::NewGuid().ToString('N')
    $child = Start-Java $cfg (Get-Arguments $cfg $token)
    try {
        Write-Host '已发起启动，正在核对进程'
        $state = @{Number=$child.Id; Birth=$child.StartTime.ToUniversalTime().Ticks.ToString(); Token=$token}
        if ((Find-Instance $cfg $state) -ne $child.Id -or $child.HasExited) { throw '未确认新进程' }
        if ($cfg.Dev) {
            Write-Host '开发进程存在，未检查应用就绪'
            $child.WaitForExit()
            return $child.ExitCode
        }
        $file = [IO.File]::Open($cfg.State, 'CreateNew', 'Write', 'None')
        try {
            $data = [Text.Encoding]::UTF8.GetBytes(($state | ConvertTo-Json -Compress))
            $file.Write($data, 0, $data.Length)
        } finally { $file.Dispose() }
        if ($child.HasExited) { throw '新进程已退出' }
        Write-Host '进程存在，未检查应用就绪'
        return 0
    } finally { $child.Dispose() }
}

function Initialize-Native {
    # 使用系统命令行分词和已固定的句柄，无需 jps 或按名称终止进程。
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class FastBeeNative {
    [DllImport("shell32.dll", CharSet = CharSet.Unicode)]
    static extern IntPtr CommandLineToArgvW(string line, out int argc);
    [DllImport("kernel32.dll")]
    static extern IntPtr LocalFree(IntPtr memory);
    [DllImport("kernel32.dll", SetLastError = true)]
    public static extern bool TerminateProcess(IntPtr handle, uint code);
    public static string[] Split(string line) {
        int count;
        IntPtr buffer = CommandLineToArgvW(line, out count);
        if (buffer == IntPtr.Zero) throw new InvalidOperationException();
        try {
            string[] parts = new string[count];
            for (int i = 0; i < count; i++)
                parts[i] = Marshal.PtrToStringUni(Marshal.ReadIntPtr(buffer, i * IntPtr.Size));
            return parts;
        } finally { LocalFree(buffer); }
    }
}
'@
}

function Invoke-Locked($cfg, $action) {
    Test-Layout $cfg
    $path = [IO.Path]::Combine($cfg.Directory, '.fastbee-admin.lock')
    $lock = [IO.File]::Open($path, 'OpenOrCreate', 'ReadWrite', 'None')
    try { return Invoke-Action $cfg $action }
    finally { $lock.Dispose() }
}

try {
    $choice = $env:FB_ACTION
    if ($env:FB_MODE -eq 'release' -and !$choice) {
        Write-Host '1 启动  2 停止  3 重启  4 状态  5 退出'
        $choice = [Console]::ReadLine()
    }
    $action = Resolve-Action $env:FB_MODE $choice
    if ($action -eq 'exit') { exit 0 }
    $cfg = Get-Layout $env:FB_SCRIPT $env:FB_MODE $env:JAVA_HOME
    Initialize-Native
    exit (Invoke-Locked $cfg $action)
} catch {
    [Console]::Error.WriteLine('操作未完成，请核查进程、锁和状态文件。' + $_.Exception.Message)
    exit 1
}
