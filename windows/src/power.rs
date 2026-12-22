use super::{Action, Result};
use std::io;
use std::path::PathBuf;
use std::process::Command;
use windows_sys::Win32::Foundation::{CloseHandle, ERROR_SUCCESS, GetLastError, HANDLE};
use windows_sys::Win32::Security::{
    AdjustTokenPrivileges, LookupPrivilegeValueW, SE_PRIVILEGE_ENABLED, TOKEN_ADJUST_PRIVILEGES,
    TOKEN_PRIVILEGES, TOKEN_QUERY,
};
use windows_sys::Win32::System::Power::SetSuspendState;
use windows_sys::Win32::System::Threading::{GetCurrentProcess, OpenProcessToken};

pub fn check_privilege() -> Result<()> {
    let name: Vec<u16> = "SeShutdownPrivilege\0".encode_utf16().collect();
    unsafe {
        let mut token: HANDLE = std::ptr::null_mut();
        if OpenProcessToken(
            GetCurrentProcess(),
            TOKEN_ADJUST_PRIVILEGES | TOKEN_QUERY,
            &mut token,
        ) == 0
        {
            return Err(io::Error::last_os_error().into());
        }
        let result = (|| {
            let mut luid = std::mem::zeroed();
            if LookupPrivilegeValueW(std::ptr::null(), name.as_ptr(), &mut luid) == 0 {
                return Err(io::Error::last_os_error());
            }
            let mut privileges: TOKEN_PRIVILEGES = std::mem::zeroed();
            privileges.PrivilegeCount = 1;
            privileges.Privileges[0].Luid = luid;
            privileges.Privileges[0].Attributes = SE_PRIVILEGE_ENABLED;
            if AdjustTokenPrivileges(
                token,
                0,
                &privileges,
                0,
                std::ptr::null_mut(),
                std::ptr::null_mut(),
            ) == 0
                || GetLastError() != ERROR_SUCCESS
            {
                return Err(io::Error::last_os_error());
            }
            Ok(())
        })();
        CloseHandle(token);
        result?;
    }
    Ok(())
}

pub fn perform(action: Action) -> Result<()> {
    match action {
        Action::Shutdown | Action::Restart => {
            // Fixed, local Windows operations without forced application closure.
            let path =
                PathBuf::from(std::env::var_os("SystemRoot").ok_or("SystemRoot is missing")?)
                    .join("System32")
                    .join("shutdown.exe");
            let flag = if action == Action::Shutdown {
                "/s"
            } else {
                "/r"
            };
            let status = Command::new(path).args([flag, "/t", "0"]).status()?;
            if !status.success() {
                return Err(format!("shutdown.exe returned {status}").into());
            }
        }
        Action::Sleep => {
            check_privilege()?;
            if !unsafe { SetSuspendState(false, false, false) } {
                return Err(io::Error::last_os_error().into());
            }
        }
    }
    Ok(())
}
