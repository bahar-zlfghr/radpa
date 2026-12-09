[CmdletBinding()]
param(
    [ValidateRange(1, 65535)]
    [int]$Port = 8782,
    [switch]$EnableAi,
    [switch]$AutoComment
)

$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$wrapper = Join-Path $project 'mvnw.cmd'

$listeners = [System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
if ($listeners | Where-Object Port -eq $Port) {
    throw "Port $Port is in use. Stop the existing process or run this script with -Port 8783."
}

$previousLoginPassword = $env:RADPA_LOGIN_PASSWORD
$loginPassword = $previousLoginPassword
if ([string]::IsNullOrWhiteSpace($loginPassword)) {
    $secureLoginPassword = Read-Host 'Radpa sign-in password' -AsSecureString
    try {
        $loginPassword = [System.Net.NetworkCredential]::new('', $secureLoginPassword).Password
    } finally {
        $secureLoginPassword.Dispose()
    }
    if ([string]::IsNullOrWhiteSpace($loginPassword) -or $loginPassword.Length -gt 1024) {
        throw 'Enter a Radpa sign-in password of at most 1024 characters.'
    }
}

$email = (Read-Host 'Atlassian account email').Trim()
if ($email -notmatch '^[^\s@]+@[^\s@]+$') {
    throw 'Enter the email address of the Atlassian account that created the token.'
}

$secureToken = Read-Host 'Jira API token' -AsSecureString
try {
    $token = [System.Net.NetworkCredential]::new('', $secureToken).Password.Trim()
} finally {
    $secureToken.Dispose()
}
if ([string]::IsNullOrWhiteSpace($token) -or $token -match '\s') {
    throw 'Enter the API token copied from Atlassian.'
}

if ($EnableAi -or $AutoComment) {
    $secureAiKey = Read-Host 'OpenAI API key' -AsSecureString
    try {
        $aiKey = [System.Net.NetworkCredential]::new('', $secureAiKey).Password.Trim()
    } finally {
        $secureAiKey.Dispose()
    }
    if ([string]::IsNullOrWhiteSpace($aiKey) -or $aiKey -match '\s') {
        throw 'Enter the OpenAI API key.'
    }
}

$previousEmail = $env:JIRA_EMAIL
$previousToken = $env:JIRA_API_TOKEN
$previousPort = $env:RADPA_PORT
$previousAiKey = $env:OPENAI_API_KEY
$previousAiEnabled = $env:RADPA_OPENAI_ENABLED
$previousAuto = $env:RADPA_JIRA_AUTO_COMMENT
$env:JIRA_EMAIL = $email
$env:JIRA_API_TOKEN = $token
$env:RADPA_PORT = [string]$Port
$env:RADPA_LOGIN_PASSWORD = $loginPassword
Remove-Variable -Name token, loginPassword
if ($EnableAi -or $AutoComment) {
    $env:OPENAI_API_KEY = $aiKey
    $env:RADPA_OPENAI_ENABLED = 'true'
    Remove-Variable -Name aiKey
}
if ($AutoComment) {
    $env:RADPA_JIRA_AUTO_COMMENT = 'true'
}

Push-Location -LiteralPath $project
try {
    Write-Host "Starting Radpa at http://127.0.0.1:$Port/"
    & $wrapper spring-boot:run
    if ($LASTEXITCODE -ne 0) {
        throw "Radpa exited with code $LASTEXITCODE. See the startup logs above."
    }
} finally {
    Pop-Location
    $env:JIRA_EMAIL = $previousEmail
    $env:JIRA_API_TOKEN = $previousToken
    $env:RADPA_PORT = $previousPort
    $env:RADPA_LOGIN_PASSWORD = $previousLoginPassword
    $env:OPENAI_API_KEY = $previousAiKey
    $env:RADPA_OPENAI_ENABLED = $previousAiEnabled
    $env:RADPA_JIRA_AUTO_COMMENT = $previousAuto
}
