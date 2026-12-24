param(
    [ValidateRange(1024, 65535)][int]$Port = 8082,
    [string]$JavaRuntimeHome = $env:JAVA_HOME,
    [switch]$SkipBuild
)
$ErrorActionPreference = 'Stop'
$env:SERVER_PORT = [string]$Port
if (-not $env:AI_INSTALLATION_DIR) {
    $env:AI_INSTALLATION_DIR = Join-Path $PSScriptRoot 'ai-learning-backend/data/eduloop-demo-installation'
}
$graphEnvironment = Join-Path $PSScriptRoot '.codex_tmp/knowledge-graph/neo4j.env'
if (Test-Path -LiteralPath $graphEnvironment) {
    $authLine = Get-Content -LiteralPath $graphEnvironment | Where-Object { $_.StartsWith('NEO4J_AUTH=') } | Select-Object -First 1
    if (-not $authLine -or $authLine.Substring(11).IndexOf('/') -lt 1) {
        throw 'The local Neo4j configuration must contain NEO4J_AUTH=user/password.'
    }
    $graphCredentials = $authLine.Substring(11).Split('/', 2)
    if (-not $env:NEO4J_USERNAME) { $env:NEO4J_USERNAME = $graphCredentials[0] }
    if (-not $env:NEO4J_PASSWORD) { $env:NEO4J_PASSWORD = $graphCredentials[1] }
    if (-not $env:NEO4J_URI) { $env:NEO4J_URI = 'bolt://127.0.0.1:7687' }
    if (-not $env:RAG_GRAPH_ENABLED) { $env:RAG_GRAPH_ENABLED = 'true' }
}
& (Join-Path $PSScriptRoot 'scripts/competition/start-local.ps1') -SkipBuild:$SkipBuild -JavaRuntimeHome $JavaRuntimeHome
