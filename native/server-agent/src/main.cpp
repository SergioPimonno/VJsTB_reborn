#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include "windows_collector.h"
#include "tls_server.h"
#include <atomic>
#include <iostream>
#include <set>

static HANDLE stopped=nullptr;
static BOOL WINAPI control(DWORD kind){if(kind==CTRL_C_EVENT||kind==CTRL_BREAK_EVENT||kind==CTRL_CLOSE_EVENT){if(stopped)SetEvent(stopped);return TRUE;}return FALSE;}
static unsigned parse(const std::wstring& text,unsigned low,unsigned high){
    if(text.empty()||text.size()>10)throw std::invalid_argument("invalid_number");uint64_t number=0;
    for(auto c:text){if(c<L'0'||c>L'9')throw std::invalid_argument("invalid_number");number=number*10+unsigned(c-L'0');}
    if(number<low||number>high)throw std::invalid_argument("number_out_of_range");return unsigned(number);
}
static std::string id(const std::wstring& text){
    if(text.empty()||text.size()>64)throw std::invalid_argument("invalid_agent_id");std::string value;
    for(auto c:text){if(!((c>=L'a'&&c<=L'z')||(c>=L'A'&&c<=L'Z')||(c>=L'0'&&c<=L'9')||c==L'-'||c==L'_'))throw std::invalid_argument("invalid_agent_id");value+=char(c);}return value;
}
static void write(const std::string& line){
    auto output=GetStdHandle(STD_OUTPUT_HANDLE);size_t offset=0;
    while(offset<line.size()){DWORD written=0;if(!WriteFile(output,line.data()+offset,DWORD(line.size()-offset),&written,nullptr)||!written)throw std::runtime_error("output_closed");offset+=written;}
}
int wmain(int argc,wchar_t** argv){
    try{
        ave::Config config;ave::ServerConfig server;bool serve=false,stopOnly=false;std::set<std::wstring> single;
        for(int i=1;i<argc;i++){
            std::wstring option=argv[i];
            if(option==L"--help"){std::cout<<"AVE Server Agent 0.0.0 / protocol 1\n--id ID [--samples N | --stream] [--interval-ms 1000..60000]\n[--pid self|PID] [--drive C] [--interfaces] [--displays] [--gpu] [--events]\nRead-only JSON lines to stdout. No listener, discovery, service or autostart by default.\nExplicit TLS: --serve --id ID --listen IPv4 --port N --allow IPv4 --identity DIRECTORY\nStop owned instance in this session: --stop --id ID\n";return 0;}
            if(option!=L"--pid"&&option!=L"--drive"&&option!=L"--allow"&&!single.insert(option).second)throw std::invalid_argument("duplicate_option");
            if(option==L"--serve"){serve=true;continue;}if(option==L"--stop"){stopOnly=true;continue;}
            if(option==L"--stream"){if(single.contains(L"--samples"))throw std::invalid_argument("conflicting_samples");config.samples=0;continue;}
            if(option==L"--interfaces"){config.interfaces=true;continue;}if(option==L"--displays"){config.displays=true;continue;}
            if(option==L"--gpu"){config.gpu=true;continue;}if(option==L"--events"){config.events=true;continue;}
            if(option!=L"--id"&&option!=L"--samples"&&option!=L"--interval-ms"&&option!=L"--pid"&&option!=L"--drive"&&option!=L"--listen"&&option!=L"--port"&&option!=L"--allow"&&option!=L"--identity")throw std::invalid_argument("unknown_option");
            if(++i==argc)throw std::invalid_argument("missing_value");std::wstring value=argv[i];
            if(option==L"--id")config.id=id(value);
            else if(option==L"--identity")server.identityDirectory=value;
            else if(option==L"--port")server.port=static_cast<unsigned short>(parse(value,0,65535));
            else if(option==L"--listen"||option==L"--allow"){
                if(value.size()>15||value.empty()||value.find_first_not_of(L"0123456789.")!=std::wstring::npos)throw std::invalid_argument("invalid_ipv4");
                std::string ip;for(auto c:value)ip+=static_cast<char>(c);if(option==L"--listen")server.bindAddress=ip;else{if(server.allowedPeers.size()>=8)throw std::invalid_argument("peer_limit");server.allowedPeers.push_back(ip);}
            }
            else if(option==L"--samples"){if(single.contains(L"--stream"))throw std::invalid_argument("conflicting_samples");config.samples=parse(value,1,1000000);}
            else if(option==L"--interval-ms")config.intervalMs=parse(value,1000,60000);
            else if(option==L"--pid"){
                auto pid=value==L"self"?GetCurrentProcessId():parse(value,1,0xffffffff);
                if(config.pids.size()>=16||std::find(config.pids.begin(),config.pids.end(),pid)!=config.pids.end())throw std::invalid_argument("invalid_pid_list");config.pids.push_back(pid);
            }else if(option==L"--drive"){
                if(value.size()!=1||value[0]<L'A'||value[0]>L'Z'||std::find(config.drives.begin(),config.drives.end(),value[0])!=config.drives.end())throw std::invalid_argument("invalid_drive");config.drives.push_back(value[0]);
            }
        }
        if(config.id.empty())throw std::invalid_argument("agent_id_required");
        auto eventName=L"Local\\AVE-Server-Agent-"+std::wstring(config.id.begin(),config.id.end());
        if(stopOnly){if(single.size()!=2||serve||!config.pids.empty()||!config.drives.empty()||!server.allowedPeers.empty())throw std::invalid_argument("stop_options_invalid");
            HANDLE target=OpenEventW(EVENT_MODIFY_STATE,FALSE,eventName.c_str());if(!target)throw std::runtime_error("agent_not_running");BOOL result=SetEvent(target);CloseHandle(target);if(!result)throw std::runtime_error("stop_failed");return 0;}
        if(serve){if(single.contains(L"--samples")||single.contains(L"--stream")||server.identityDirectory.empty()||server.bindAddress.empty()||!single.contains(L"--port")||server.allowedPeers.empty())throw std::invalid_argument("explicit_server_options_required");}
        else if(!server.identityDirectory.empty()||!server.bindAddress.empty()||single.contains(L"--port")||!server.allowedPeers.empty())throw std::invalid_argument("serve_required");
        // Avoid critical-error dialogs from unavailable devices on an unattended show machine.
        SetErrorMode(SEM_FAILCRITICALERRORS|SEM_NOOPENFILEERRORBOX);
        stopped=CreateEventW(nullptr,TRUE,FALSE,serve?eventName.c_str():nullptr);if(!stopped)throw std::runtime_error("stop_event_failed");
        if(serve&&GetLastError()==ERROR_ALREADY_EXISTS)throw std::runtime_error("agent_already_running");SetConsoleCtrlHandler(control,TRUE);
        if(serve){ave::serve_tls(config,server,stopped);SetConsoleCtrlHandler(control,FALSE);CloseHandle(stopped);stopped=nullptr;return 0;}
        ave::WindowsCollector collector(config);auto run=ave::new_run_id();uint64_t began=GetTickCount64(),sequence=0;
        while(WaitForSingleObject(stopped,0)!=WAIT_OBJECT_0){
            uint64_t start=GetTickCount64();auto snapshot=collector.collect(start-began);uint64_t ended=GetTickCount64();
            write(snapshot.json(config,run,++sequence,ended-began,ave::utc_now(),double(ended-start))+"\n");
            if(config.samples&&sequence>=config.samples)break;
            DWORD wait=ended-start<config.intervalMs?DWORD(config.intervalMs-(ended-start)):0;
            if(WaitForSingleObject(stopped,wait)==WAIT_OBJECT_0)break;
        }
        SetConsoleCtrlHandler(control,FALSE);CloseHandle(stopped);stopped=nullptr;return 0;
    }catch(const std::exception& failure){
        if(stopped){SetConsoleCtrlHandler(control,FALSE);CloseHandle(stopped);stopped=nullptr;}
        // Only fixed operation codes are emitted; arguments, paths and Windows messages are not logged.
        std::cerr<<"AVE Server Agent: "<<failure.what()<<"\n";return 2;
    }
}
