$ErrorActionPreference = 'Stop'

Set-Location -Path $PSScriptRoot

$isWin = [System.Environment]::OSVersion.Platform -eq [System.PlatformID]::Win32NT

function Resolve-MavenCommand {
    # 1. Maven Wrapper in project root
    $wrapperName = if ($isWin) { 'mvnw.cmd' } else { 'mvnw' }
    $wrapperPath = Join-Path $PSScriptRoot $wrapperName
    if (Test-Path -LiteralPath $wrapperPath -PathType Leaf) {
        return $wrapperPath
    }

    # 2. Maven on PATH
    $pathCmd = Get-Command mvn -ErrorAction SilentlyContinue
    if ($null -ne $pathCmd) {
        return $pathCmd.Source
    }

    # 3. MAVEN_HOME / M2_HOME
    $binName = if ($isWin) { 'mvn.cmd' } else { 'mvn' }
    foreach ($homeVar in @($env:MAVEN_HOME, $env:M2_HOME)) {
        if (-not [string]::IsNullOrWhiteSpace($homeVar)) {
            $candidate = Join-Path $homeVar (Join-Path 'bin' $binName)
            if (Test-Path -LiteralPath $candidate -PathType Leaf) {
                return $candidate
            }
        }
    }

    # 4. Bundled Maven inside JetBrains IntelliJ IDEA
    if ($isWin) {
        $searchRoots = @()
        if (-not [string]::IsNullOrWhiteSpace($env:ProgramFiles)) {
            $searchRoots += (Join-Path $env:ProgramFiles 'JetBrains')
        }
        if (-not [string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
            $searchRoots += (Join-Path $env:LOCALAPPDATA 'Programs')
        }

        foreach ($root in $searchRoots) {
            if (-not (Test-Path -LiteralPath $root -PathType Container)) {
                continue
            }
            $ideaDirs = Get-ChildItem -LiteralPath $root -Directory -Filter 'IntelliJ IDEA*' -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending
            foreach ($ideaDir in $ideaDirs) {
                $pluginsDir = Join-Path $ideaDir.FullName 'plugins'
                if (-not (Test-Path -LiteralPath $pluginsDir -PathType Container)) {
                    continue
                }
                $mavenPlugins = Get-ChildItem -LiteralPath $pluginsDir -Directory -Filter 'maven*' -ErrorAction SilentlyContinue
                foreach ($pluginDir in $mavenPlugins) {
                    $candidate = Join-Path $pluginDir.FullName 'lib\maven3\bin\mvn.cmd'
                    if (Test-Path -LiteralPath $candidate -PathType Leaf) {
                        return $candidate
                    }
                }
            }
        }
    } else {
        foreach ($brewPath in @('/opt/homebrew/bin/mvn', '/usr/local/bin/mvn')) {
            if (Test-Path -LiteralPath $brewPath -PathType Leaf) {
                return $brewPath
            }
        }
    }

    return $null
}

$mvnCmd = Resolve-MavenCommand
if ([string]::IsNullOrWhiteSpace($mvnCmd)) {
    Write-Error 'Apache Maven was not found. Install Maven 3.9+ and add it to PATH, set MAVEN_HOME, or install IntelliJ IDEA.'
    exit 1
}

& $mvnCmd javafx:run @args
exit $LASTEXITCODE
