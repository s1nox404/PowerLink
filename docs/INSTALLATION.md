# Installation

## 1. Connect the devices to Tailscale

Install [Tailscale for Windows](https://tailscale.com/download/windows) and [Tailscale for Android](https://play.google.com/store/apps/details?id=com.tailscale.ipn). Sign in to the same personal account on both devices and verify that both are connected.

## 2. Configure Windows

1. Extract the archive and keep `PowerLink.exe` in a stable folder.
2. Open PowerShell as an administrator in that folder.
3. Run the initial configuration command.

```powershell
.\PowerLink.exe setup
```

If Tailscale requests approval to enable HTTPS and Serve, open the displayed consent link and approve it. Run the setup command again if it exits before completion.

PowerLink displays an HTTPS address and a pairing code after setup. Keep the pairing code private.

Close the administrator terminal. Double-click `PowerLink.exe` as your normal Windows user to start the companion. Keep it running while you need remote control.

### Start automatically at sign-in

Press Windows+R, enter `shell:startup`, and place a shortcut to `PowerLink.exe` in that folder. This starts the companion when you sign in to Windows. Availability before Windows sign-in requires a different Windows service deployment.

## 3. Install Android

1. Transfer `PowerLink.apk` to the phone.
2. Open it and authorize installation from the selected source if Android prompts you.
3. Open PowerLink.
4. Enter the Tailscale HTTPS address and pairing code displayed during Windows setup.
5. Tap **Save configuration**, then **Check connection**.

A successful request displays **PC online · secure connection**.

Optional installation through an already authorized ADB connection:

```shell
adb install -r PowerLink.apk
```

## 4. Set up Wake-on-LAN

Enable Wake-on-LAN in your motherboard's BIOS/UEFI and in the Windows Ethernet adapter settings. In Device Manager, make sure the supported Ethernet device is permitted to wake the computer.

Find the MAC address of the physical Ethernet adapter:

```powershell
Get-NetAdapter -Physical | Select-Object Name, MacAddress, Status
```

Enter that MAC address into PowerLink and save the configuration. The phone must be connected to the home Wi-Fi and the PC must be attached to the same local network.

Wake from shutdown depends on the motherboard, adapter, firmware, and power settings. Check the hardware documentation if waking from sleep works but waking from a fully powered-off state does not.

[Tailscale setup documentation](https://tailscale.com/docs/features/tailscale-serve)
