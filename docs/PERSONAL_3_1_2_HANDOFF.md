# Personal 3.1.2: Android command handoff

- Copy a single JSON object in ChatGPT and tap Import copied command in AIBridge. No manual text-field paste required.
- If the sending app exposes Android text sharing, choose AIBridge. The app stages only validated JSON on Automation. Whole chat transcripts and URLs are rejected. ChatGPT's share availability varies; clipboard is the fallback.
- Review & run and Allow once remain separate explicit steps. Never run on receiving an intent or reading the clipboard. Clipboard is read only on button press.
- Share result uses Android Sharesheet; select ChatGPT if listed. Otherwise copy result and paste manually. Neither delivery to a specific conversation nor direct ChatGPT execution is guaranteed.
- No cloud, API key, paid service, accessibility permission, background clipboard polling, arbitrary action, or new network target.
- Phone gates: share valid text on cold/warm launch, invalid/trailing/oversize input rejected, no automatic approval, clipboard import, rotation, deny, stop/background, result share/copy, existing fixture and public demo regressions.
- CI and phone verification pending at commit. Stable signing remains owner-configured.
