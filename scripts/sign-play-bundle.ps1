#Requires -Version 7.0
[CmdletBinding(DefaultParameterSetName = "Sign")]
param(
    [Parameter(Mandatory)][string]$BundlePath,
    [Parameter(Mandatory)][string]$UploadCertificateSha256,
    [Parameter(Mandatory, ParameterSetName = "Sign")][string]$KeyStorePath,
    [Parameter(Mandatory, ParameterSetName = "Sign")][string]$KeyAlias,
    [Parameter(Mandatory, ParameterSetName = "Sign")][string]$OutputPath,
    [Parameter(Mandatory, ParameterSetName = "Verify")][switch]$VerifyOnly
)

$ErrorActionPreference = "Stop"
$certificate = ($UploadCertificateSha256 -replace "[:\s]", "").ToUpperInvariant()
if ($certificate -notmatch "^[0-9A-F]{64}$") {
    throw "Enter the 64 hexadecimal digits from the Play upload certificate's SHA-256 fingerprint."
}
$bundle = (Resolve-Path -LiteralPath $BundlePath).Path

function Get-JdkTool([string]$Name) {
    if ($env:JAVA_HOME) {
        $executable = if ($IsWindows) { "$Name.exe" } else { $Name }
        $path = Join-Path $env:JAVA_HOME "bin/$executable"
        if (Test-Path -LiteralPath $path -PathType Leaf) { return $path }
    }
    return (Get-Command $Name -CommandType Application -ErrorAction Stop).Source
}

function Confirm-BundleSignature([string]$Path) {
    $java = Get-JdkTool "java"
    $verifier = Join-Path $PSScriptRoot "VerifyPlayBundle.java"
    & $java $verifier $Path $certificate
    if ($LASTEXITCODE -ne 0) {
        throw "The bundle could not be verified against the expected upload certificate."
    }
}

if ($VerifyOnly) {
    Confirm-BundleSignature $bundle
    Get-FileHash -LiteralPath $bundle -Algorithm SHA256
    return
}

$keystore = (Resolve-Path -LiteralPath $KeyStorePath).Path
$output = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)
if (-not $output.EndsWith(".aab", [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "The output filename must end in .aab."
}
if (Test-Path -LiteralPath $output) {
    throw "The output already exists. Choose a fresh path."
}
$directory = Split-Path -Parent $output
[void][System.IO.Directory]::CreateDirectory($directory)
$staging = Join-Path $directory (".starlit-signing-" + [System.Guid]::NewGuid().ToString("N") + ".aab")

$signer = [System.Diagnostics.ProcessStartInfo]::new((Get-JdkTool "jarsigner"))
$signer.UseShellExecute = $false
$storeVariable = "STARLIT_PLAY_SIGN_STOREPASS"
$keyVariable = "STARLIT_PLAY_SIGN_KEYPASS"
foreach ($argument in @(
    "-keystore", $keystore, "-storepass:env", $storeVariable, "-keypass:env", $keyVariable,
    "-signedjar", $staging, $bundle, $KeyAlias
)) {
    $signer.ArgumentList.Add($argument)
}

$storePassword = $null
$keyPassword = $null
try {
    $storePassword = Read-Host "Upload keystore password" -AsSecureString
    if ($storePassword.Length -eq 0) { throw "The upload keystore password is required." }
    $keyPassword = Read-Host "Upload key password (Enter if same as keystore password)" -AsSecureString
    $signer.Environment[$storeVariable] = [PSCredential]::new("upload", $storePassword).GetNetworkCredential().Password
    $signer.Environment[$keyVariable] = if ($keyPassword.Length -eq 0) {
        $signer.Environment[$storeVariable]
    } else {
        [PSCredential]::new("upload", $keyPassword).GetNetworkCredential().Password
    }
    $process = [System.Diagnostics.Process]::Start($signer)
    try {
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw "jarsigner did not sign the bundle." }
    } finally {
        $process.Dispose()
    }
    Confirm-BundleSignature $staging
    [System.IO.File]::Move($staging, $output)
    Get-FileHash -LiteralPath $output -Algorithm SHA256
} finally {
    [void]$signer.Environment.Remove($storeVariable)
    [void]$signer.Environment.Remove($keyVariable)
    if ($null -ne $keyPassword) { $keyPassword.Dispose() }
    if ($null -ne $storePassword) { $storePassword.Dispose() }
    if (Test-Path -LiteralPath $staging) { Remove-Item -LiteralPath $staging }
}
