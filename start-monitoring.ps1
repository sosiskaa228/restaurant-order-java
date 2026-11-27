param([switch]$SkipBuild)

$ErrorActionPreference = 'Stop'
$runtime = Join-Path $PSScriptRoot '.monitoring-runtime'
$processes = [Collections.Generic.List[Diagnostics.Process]]::new()
$processNames = @{}

function Test-LocalPort([int]$Port) {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $Port)
    try {
        $listener.ExclusiveAddressUse = $true
        $listener.Start()
        return $true
    } catch [Net.Sockets.SocketException] {
        return $false
    } finally {
        $listener.Stop()
    }
}

function Get-MonitoringExecutable($Name, $ExeName, $Url, [long]$ArchiveLength) {
    $destination = Join-Path $runtime $Name
    $executable = Get-ChildItem -LiteralPath $destination -Filter $ExeName -File -Recurse -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($executable) {
        return $executable.FullName
    }

    $archive = Join-Path $runtime "$Name.zip"
    if (!(Test-Path -LiteralPath $archive) -or (Get-Item -LiteralPath $archive).Length -ne $ArchiveLength) {
        Write-Host "Downloading $Name. An interrupted download will resume on the next run."
        & curl.exe --fail --location --continue-at - --output $archive $Url
        if ($LASTEXITCODE -ne 0 -or (Get-Item -LiteralPath $archive).Length -ne $ArchiveLength) {
            throw "Could not finish downloading $Name."
        }
    }

    Write-Host "Extracting $Name..."
    Expand-Archive -LiteralPath $archive -DestinationPath $destination -Force
    $executable = Get-ChildItem -LiteralPath $destination -Filter $ExeName -File -Recurse | Select-Object -First 1
    if (!$executable) {
        throw "$ExeName is missing from the extracted archive."
    }
    return $executable.FullName
}

function Start-MonitoringProcess($Name, $Executable, $Arguments) {
    $process = Start-Process -FilePath $Executable -ArgumentList $Arguments -PassThru -WindowStyle Hidden `
        -RedirectStandardOutput (Join-Path $runtime "$Name.out.log") `
        -RedirectStandardError (Join-Path $runtime "$Name.err.log")
    $processes.Add($process)
    $processNames[$process.Id] = $Name
}

function Assert-MonitoringProcesses {
    foreach ($process in $processes) {
        if ($process.HasExited) {
            $name = $processNames[$process.Id]
            $log = Join-Path $runtime "$name.err.log"
            $message = Get-Content -LiteralPath $log -TotalCount 1 -ErrorAction SilentlyContinue
            throw "$name (PID $($process.Id)) stopped. $message Log: $log"
        }
    }
}

function Wait-MonitoringService($Name, [scriptblock]$IsReady) {
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        Assert-MonitoringProcesses
        try {
            if (& $IsReady) {
                return
            }
        } catch {
            Write-Verbose $_.Exception.Message
        }
        Start-Sleep -Seconds 1
    }
    throw "$Name did not become ready. See logs in $runtime."
}

$grafanaSettings = @{
    GF_PATHS_PROVISIONING = Join-Path $runtime 'provisioning'
    GF_PATHS_DATA = Join-Path $runtime 'grafana-data'
    GF_PATHS_LOGS = Join-Path $runtime 'grafana-logs'
    GF_SERVER_HTTP_ADDR = '127.0.0.1'
    GF_SERVER_HTTP_PORT = '3000'
}
$previousSettings = @{}

Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Path $runtime -Force | Out-Null
    foreach ($port in 9090, 3000) {
        if (!(Test-LocalPort $port)) {
            throw "Port $port is already in use. Close the other monitoring instance before retrying."
        }
    }
    $appPort = 8081..8090 | Where-Object { Test-LocalPort $_ } | Select-Object -First 1
    if (!$appPort) {
        throw 'No available application port in the range 8081-8090.'
    }
    if ($appPort -ne 8081) {
        Write-Host "Port 8081 is in use. The application will use port $appPort."
    }

    if (!$SkipBuild) {
        & mvn -B clean package
        if ($LASTEXITCODE -ne 0) {
            throw 'Maven build failed.'
        }
    }
    $jar = Join-Path $PSScriptRoot 'target/food-delivery-1.0-SNAPSHOT.jar'
    if (!(Test-Path -LiteralPath $jar)) {
        throw 'Application JAR is missing. Run without -SkipBuild.'
    }
    $java = if ($env:JAVA_HOME) {
        Join-Path $env:JAVA_HOME 'bin/java.exe'
    } else {
        (Get-Command java.exe -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
    }

    $prometheus = Get-MonitoringExecutable 'prometheus' 'prometheus.exe' `
        'https://github.com/prometheus/prometheus/releases/download/v3.5.0/prometheus-3.5.0.windows-amd64.zip' 125007492
    $grafana = Get-MonitoringExecutable 'grafana' 'grafana.exe' `
        'https://dl.grafana.com/oss/release/grafana-12.1.1.windows-amd64.zip' 278458277

    $prometheusConfig = Join-Path $runtime 'prometheus.yml'
    (Get-Content -LiteralPath 'monitoring/prometheus.yml' -Raw).Replace('host.docker.internal:8081', "127.0.0.1:${appPort}") |
        Set-Content -LiteralPath $prometheusConfig -Encoding UTF8
    $provisioning = $grafanaSettings.GF_PATHS_PROVISIONING
    $datasources = Join-Path $provisioning 'datasources'
    $dashboards = Join-Path $provisioning 'dashboards'
    $grafanaDirectories = $datasources, $dashboards, $grafanaSettings.GF_PATHS_DATA, $grafanaSettings.GF_PATHS_LOGS
    New-Item -ItemType Directory -Path $grafanaDirectories -Force | Out-Null
    (Get-Content -LiteralPath 'monitoring/grafana/provisioning/datasources/prometheus.yml' -Raw).
        Replace('http://prometheus:9090', 'http://127.0.0.1:9090') |
        Set-Content -LiteralPath (Join-Path $datasources 'prometheus.yml') -Encoding UTF8
    $dashboardPath = (Join-Path $PSScriptRoot 'monitoring/grafana/dashboards').Replace('\', '/').Replace("'", "''")
    (Get-Content -LiteralPath 'monitoring/grafana/provisioning/dashboards/food-delivery.yml' -Raw).
        Replace('/etc/grafana/dashboards', "'$dashboardPath'") |
        Set-Content -LiteralPath (Join-Path $dashboards 'food-delivery.yml') -Encoding UTF8

    foreach ($setting in $grafanaSettings.GetEnumerator()) {
        $previousSettings[$setting.Key] = [Environment]::GetEnvironmentVariable($setting.Key)
        [Environment]::SetEnvironmentVariable($setting.Key, $setting.Value)
    }

    $prometheusData = Join-Path $runtime 'prometheus-data'
    $grafanaHome = Split-Path -Parent (Split-Path -Parent $grafana)
    Start-MonitoringProcess 'application' $java @(
        '-Dmetrics.bind=127.0.0.1', "-Dmetrics.port=$appPort", '-jar', ('"{0}"' -f $jar), '--serve'
    )
    Start-MonitoringProcess 'prometheus' $prometheus @(
        ('--config.file="{0}"' -f $prometheusConfig)
        ('--storage.tsdb.path="{0}"' -f $prometheusData)
        '--web.listen-address=127.0.0.1:9090'
    )
    Start-MonitoringProcess 'grafana' $grafana @('server', ('--homepath="{0}"' -f $grafanaHome))

    Wait-MonitoringService 'Prometheus target' {
        $targets = (Invoke-RestMethod 'http://127.0.0.1:9090/api/v1/targets' -TimeoutSec 2).data.activeTargets
        $targets | Where-Object { $_.labels.job -eq 'food-delivery' -and $_.health -eq 'up' }
    }
    Wait-MonitoringService 'Grafana' {
        (Invoke-RestMethod 'http://127.0.0.1:3000/api/health' -TimeoutSec 2).database -eq 'ok'
    }
    Write-Host "Metrics:    http://127.0.0.1:${appPort}/metrics"
    Write-Host 'Prometheus: http://127.0.0.1:9090/targets (food-delivery is UP)'
    Write-Host 'Grafana:    http://127.0.0.1:3000/d/food-delivery-lr6/monitoring-dostavki-edy'
    Write-Host 'Press Ctrl+C to stop the lab.'
    while ($true) {
        Start-Sleep -Seconds 1
        Assert-MonitoringProcesses
    }
} finally {
    foreach ($process in $processes) {
        if (!$process.HasExited) {
            Stop-Process -Id $process.Id -ErrorAction SilentlyContinue
        }
        $process.Dispose()
    }
    foreach ($setting in $previousSettings.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($setting.Key, $setting.Value)
    }
    Pop-Location
}
