# Usage

| Control | Behavior |
|---|---|
| Wake PC | Sends a Wake-on-LAN magic packet through home Wi-Fi. |
| Shut down PC | Requests a normal Windows shutdown. |
| Restart PC | Requests a normal Windows restart. |
| Sleep | Requests Windows sleep with wake events enabled. |
| Check connection | Verifies that the companion is online and the pairing is valid. |

Shutdown, restart and sleep require the companion and Tailscale to be running. Confirm the selected action after saving open work.

The **Command accepted by the PC** message confirms receipt of the command. Windows can still delay or reject the requested power transition.

## Manage the pairing

Display the current pairing information from a PowerShell terminal in the application folder:

```powershell
.\PowerLink.exe pairing
```

The pairing code does not expire automatically. To replace it, run:

```powershell
.\PowerLink.exe rotate
```

Restart the Windows companion and enter the new code in the Android app before saving the configuration.

Use the following command to check Windows power privileges and the Tailscale connection:

```powershell
.\PowerLink.exe check
```

Press Ctrl+C in the companion window to stop it. To remove the dedicated Tailscale Serve route, run the following in an administrator terminal:

```powershell
tailscale serve --https=8443 off
```

## Troubleshooting

| Symptom | What to check |
|---|---|
| Cannot resolve the Tailscale hostname | Verify MagicDNS and Tailscale DNS are enabled. A custom Android Private DNS provider may interfere. Try Automatic DNS if appropriate for your device. |
| Connection refused or times out | Check that Tailscale is connected on both devices, that the companion is running, and that your tailnet permits access. |
| Pairing not authorized | Check that both devices use the paired account and that the pairing code matches. |
| Wake packet sent but PC stays off | Check the Ethernet MAC address, firmware Wake-on-LAN settings, Windows device wake permissions, and the supported sleep or shutdown states. |
| Sleep or shutdown is accepted but does not happen | Check the Windows companion output and system power settings. |
| Remote connection is unavailable after a restart | Start the companion after Windows sign-in or configure a startup shortcut as described in the installation guide. |

To confirm remote access, disconnect the phone from home Wi-Fi, leave Tailscale connected over mobile data, and select **Check connection**.
