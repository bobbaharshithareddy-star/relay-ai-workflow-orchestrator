# Kill-and-resume drill for Relay on Windows PowerShell.
# Prereqs: mock world on :9210 and Relay started from the JAR:  java -jar backend\target\relay-orchestrator-1.0.0.jar
$Base = "http://localhost:8080"; $World = "http://localhost:9210"; $Token = "relay-demo-token"
$Jar = "backend\target\relay-orchestrator-1.0.0.jar"
$H = @{ Authorization = "Bearer $Token" }

Write-Host "== 1. reset mock world"
Invoke-RestMethod -Method Post -Uri "$World/admin/reset" -Body "{}" | Out-Null

Write-Host "== 2. trigger wf_slow_fulfillment (pay_201)"
$body = '{"input":{"order_id":"ord_2003","customer_email":"lena@example.com"}}'
$run = (Invoke-RestMethod -Method Post -Uri "$Base/workflows/wf_slow_fulfillment/trigger" -Headers $H -ContentType "application/json" -Body $body).run_id
Write-Host "run: $run"

Write-Host "== 3. wait for confirmation e-mail"
do { Start-Sleep -Milliseconds 500; $l = Invoke-RestMethod "$World/admin/ledger" } until ($l.entries | Where-Object { $_.action -eq "email.send" })
Start-Sleep -Seconds 2

Write-Host "== 4. kill the Relay JVM during the delay"
$proc = Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -like "*relay-orchestrator*" } | Select-Object -First 1
Stop-Process -Id $proc.ProcessId -Force
Write-Host "killed pid $($proc.ProcessId) at $(Get-Date -Format T)"

Write-Host "== 5. restart Relay"
Start-Process java -ArgumentList "-jar", $Jar -RedirectStandardOutput "relay-restart.log" -NoNewWindow
do { Start-Sleep 1; try { $ok = Invoke-RestMethod "$Base/health" } catch { $ok = $null } } until ($ok)

Write-Host "== 6. wait for the run"
do { Start-Sleep 2; $st = (Invoke-RestMethod "$Base/runs/$run" -Headers $H).status; Write-Host "  status: $st" } until ($st -in @("succeeded","failed"))

Write-Host "== 7. duplication check"
python scripts\duplication_check.py --url $World
