#define UNICODE
#define _UNICODE
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <wchar.h>

static int fail(const WCHAR *text) {
    MessageBoxW(NULL,text,L"Subnote",MB_ICONERROR | MB_OK);
    return 1;
}
int WINAPI WinMain(HINSTANCE inst,HINSTANCE prev,LPSTR args,int show) {
    static WCHAR root[32768], exe[32768], app[32768], cmd[32768];
    DWORD size=GetModuleFileNameW(NULL,root,32768);
    if(!size || size>32000 || !wcsrchr(root,L'\\'))return fail(L"Please extract Subnote to a shorter path.");
    *wcsrchr(root,L'\\')=0;
    swprintf(exe,32768,L"%ls\\runtime\\bin\\javaw.exe",root);
    swprintf(app,32768,L"%ls\\app",root);
    swprintf(cmd,32768,L"%ls\\Subnote.jar",app);
    if(GetFileAttributesW(cmd)==INVALID_FILE_ATTRIBUTES || GetFileAttributesW(exe)==INVALID_FILE_ATTRIBUTES)
        return fail(L"Распакуйте ZIP-архив целиком. Рядом с Subnote.exe должны находиться папки app и runtime.");
    swprintf(cmd,32768,L"\"%ls\" -Xmx512m -Dfile.encoding=UTF-8 -jar Subnote.jar",exe);
    STARTUPINFOW startup={0};
    startup.cb=sizeof(startup);
    PROCESS_INFORMATION process={0};
    if(!CreateProcessW(exe,cmd,NULL,NULL,FALSE,0,NULL,app,&startup,&process))
        return fail(L"Не удалось запустить Subnote. Распакуйте приложение в отдельную папку, например C:\\Subnote.");
    CloseHandle(process.hThread);
    CloseHandle(process.hProcess);
    return 0;
}
