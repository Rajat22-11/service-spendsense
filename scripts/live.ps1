<#
.SYNOPSIS
  Loads .env into this process and starts the ledger against the real services. Nothing is printed from .env.
.EXAMPLE
  .\scripts\live.ps1                  # consume events and serve the API
  .\scripts\live.ps1 -NoKafka         # serve the API only
#>
param(
    [switch]$NoKafka,
    [string]$EnvFile = '.env'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

# Reads KEY=value lines. A quoted value or a PEM block may span several lines.
function Read-EnvFile([string]$Path) {
    $values = @{}
    $lines = @(Get-Content -LiteralPath $Path -Encoding UTF8)
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -notmatch '^\s*([A-Za-z_]\w*)\s*=(.*)$') { continue }
        $name = $Matches[1]
        $value = $Matches[2].Trim()
        if ($value.StartsWith('"')) {
            while (($value.Length -lt 2 -or -not $value.EndsWith('"')) -and $i + 1 -lt $lines.Count) {
                $i++
                $value += "`n" + $lines[$i].Trim()
            }
            if ($value.Length -lt 2 -or -not $value.EndsWith('"')) { throw "Unclosed quote for $name in $Path" }
            $value = $value.Substring(1, $value.Length - 2)
        }
        elseif ($value.Length -ge 2 -and $value.StartsWith("'") -and $value.EndsWith("'")) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        elseif ($value.StartsWith('-----BEGIN ')) {
            # An unquoted PEM block runs until its END line.
            while ($value -notmatch '-----END [A-Z ]+-----' -and $i + 1 -lt $lines.Count) {
                $i++
                $value += "`n" + $lines[$i].Trim()
            }
        }
        $values[$name] = $value
    }
    return $values
}

$envPath = if ([IO.Path]::IsPathRooted($EnvFile)) { $EnvFile } else { Join-Path $root $EnvFile }
$settings = Read-EnvFile $envPath
$caFile = Join-Path $root 'ca.pem'
if (-not $settings['KAFKA_CA_CERT'] -and (Test-Path -LiteralPath $caFile)) {
    $settings['KAFKA_CA_CERT'] = Get-Content -LiteralPath $caFile -Raw
}

if ($settings['SPRING_PROFILES_ACTIVE'] -match 'aiven') {
    $ca = $settings['KAFKA_CA_CERT']
    if ($ca -notmatch '-----BEGIN CERTIFICATE-----' -or $ca -notmatch '-----END CERTIFICATE-----') {
        throw "KAFKA_CA_CERT is missing or incomplete. Put it in $EnvFile inside double quotes, or save it as ca.pem."
    }

    # A user's access certificate looks the same as the CA certificate but cannot verify the broker.
    $base64 = [regex]::Match($ca, '(?s)-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----').Groups[1].Value
    $bytes = [Convert]::FromBase64String(($base64 -replace '\s', ''))
    $cert = New-Object System.Security.Cryptography.X509Certificates.X509Certificate2 -ArgumentList (, $bytes)
    $isCa = $cert.Extensions | Where-Object {
        $_ -is [System.Security.Cryptography.X509Certificates.X509BasicConstraintsExtension] -and $_.CertificateAuthority
    }
    if (-not $isCa) {
        throw "KAFKA_CA_CERT is not a CA certificate (it is '$($cert.Subject)'). Download the CA certificate from the Aiven Console, not the Access certificate."
    }
}

if ($NoKafka) { $settings['KAFKA_LISTENER_ENABLED'] = 'false' }

$previous = @{}
Push-Location $root
try {
    foreach ($name in $settings.Keys) {
        $previous[$name] = [Environment]::GetEnvironmentVariable($name)
        [Environment]::SetEnvironmentVariable($name, $settings[$name])
    }
    .\mvnw.cmd -B spring-boot:run
    $code = $LASTEXITCODE
}
finally {
    foreach ($name in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($name, $previous[$name])
    }
    Pop-Location
}
exit $code
