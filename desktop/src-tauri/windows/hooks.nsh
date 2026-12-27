; The app was called StatsRader up to 0.4.12. For Windows that is another program, so this moves an existing
; installation over: shortcuts follow, then the old program and its uninstall entry are removed.
; Settings and keys are in %LOCALAPPDATA%\BedwarsTab and are not touched.
!define /ifndef FORMER_NAME "StatsRader"
!define /ifndef FORMER_EXE "statsrader.exe"
!define FORMER_UNINSTKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\${FORMER_NAME}"
!define FORMER_DIRKEY "${MANUKEY}\${FORMER_NAME}"

Var FormerDir

!macro NSIS_HOOK_PREINSTALL
  ReadRegStr $FormerDir SHCTX "${FORMER_DIRKEY}" ""
  ${If} $FormerDir != ""
  ${AndIf} ${FileExists} "$FormerDir\${FORMER_EXE}"
    !insertmacro CheckIfAppIsRunning "$FormerDir\${FORMER_EXE}" "${FORMER_NAME}"
  ${Else}
    StrCpy $FormerDir ""
  ${EndIf}
!macroend

; "Start in" of a shortcut; the old folder no longer exists.
!macro SetShortcutFolder shortcut folder
  !insertmacro ComHlpr_CreateInProcInstance ${CLSID_ShellLink} ${IID_IShellLink} r0 ""
  ${If} $0 P<> 0
    ${IUnknown::QueryInterface} $0 '("${IID_IPersistFile}",.r1)'
    ${If} $1 P<> 0
      ${IPersistFile::Load} $1 '("${shortcut}", ${STGM_READWRITE})'
      ${IShellLink::SetWorkingDirectory} $0 '(w "${folder}")'
      ${IPersistFile::Save} $1 '("${shortcut}",1)'
      ${IUnknown::Release} $1 ""
    ${EndIf}
    ${IUnknown::Release} $0 ""
  ${EndIf}
!macroend

; Replaces a shortcut to the old program; one the user deleted is not brought back.
!macro MoveFormerShortcut folder
  !insertmacro IsShortcutTarget "${folder}\${FORMER_NAME}.lnk" "$FormerDir\${FORMER_EXE}"
  Pop $0
  ${If} $0 = 1
    Delete "${folder}\${FORMER_NAME}.lnk"
    CreateShortcut "${folder}\${PRODUCTNAME}.lnk" "$INSTDIR\${MAINBINARYNAME}.exe"
    !insertmacro SetLnkAppUserModelId "${folder}\${PRODUCTNAME}.lnk"
  ${EndIf}
!macroend

!macro NSIS_HOOK_POSTINSTALL
  ${If} $FormerDir != ""
    !insertmacro MoveFormerShortcut "$SMPROGRAMS"
    !insertmacro MoveFormerShortcut "$DESKTOP"
    ; Windows finds a pinned icon by its file name, so only its target changes.
    !define FORMER_PIN "$APPDATA\Microsoft\Internet Explorer\Quick Launch\User Pinned\TaskBar\${FORMER_NAME}.lnk"
    !insertmacro IsShortcutTarget "${FORMER_PIN}" "$FormerDir\${FORMER_EXE}"
    Pop $0
    ${If} $0 = 1
      !insertmacro SetShortcutTarget "${FORMER_PIN}" "$INSTDIR\${MAINBINARYNAME}.exe"
      !insertmacro SetShortcutFolder "${FORMER_PIN}" "$INSTDIR"
    ${EndIf}
    Delete "$FormerDir\${FORMER_EXE}"
    ${If} $FormerDir != $INSTDIR
      Delete "$FormerDir\uninstall.exe"
      RMDir "$FormerDir" ; only when it is empty
    ${EndIf}
    DeleteRegKey SHCTX "${FORMER_UNINSTKEY}"
    DeleteRegKey SHCTX "${FORMER_DIRKEY}"
  ${EndIf}
!macroend
