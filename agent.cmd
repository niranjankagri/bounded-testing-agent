@echo off
rem CLI: agent run [goal^|all] [--build defects^|hardened^|both] [--model replay^|ollama^|record] ^| approvals ^<run^> ^| approve ^<run^> ^<id^> --by ^<name^> ^| app [port] [defects]
call "%~dp0mvnw.cmd" -q -B -f "%~dp0pom.xml" test-compile exec:exec@cli -Dcli="%*"
