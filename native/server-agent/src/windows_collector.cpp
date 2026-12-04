#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <iphlpapi.h>
#include <netioapi.h>
#include <psapi.h>
#include <dxgi1_2.h>
#include <winevt.h>
#include <wrl/client.h>
#include "windows_collector.h"
#include <array>
#include <algorithm>

namespace ave {
using Microsoft::WRL::ComPtr;
static uint64_t ticks(FILETIME t){return (uint64_t(t.dwHighDateTime)<<32)|t.dwLowDateTime;}
static std::string utf8(const wchar_t* text){
    int size=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,text,-1,nullptr,0,nullptr,nullptr);
    if(size<1||size>4096)return "";std::string result(size,'\0');
    if(!WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,text,-1,result.data(),size,nullptr,nullptr))return "";
    result.pop_back();return result;
}
std::string utc_now(){SYSTEMTIME t{};GetSystemTime(&t);char b[32];sprintf_s(b,"%04u-%02u-%02uT%02u:%02u:%02u.%03uZ",t.wYear,t.wMonth,t.wDay,t.wHour,t.wMinute,t.wSecond,t.wMilliseconds);return b;}
std::string new_run_id(){GUID id{};if(FAILED(CoCreateGuid(&id)))throw std::runtime_error("run_id_failed");wchar_t text[40];StringFromGUID2(id,text,40);return utf8(text);}
static Field observed(std::string value,std::string unit,uint64_t now){return {std::move(value),std::move(unit),"observed","",now};}
static Field missing(std::string reason,uint64_t now,std::string quality="unknown"){return {"null","",std::move(quality),std::move(reason),now};}
static std::string error(DWORD code){return "win32_"+std::to_string(code);}
static std::string luid(LUID id){return std::to_string(uint32_t(id.HighPart))+"_"+std::to_string(id.LowPart);}
struct Handle{HANDLE value=nullptr;~Handle(){if(value&&value!=INVALID_HANDLE_VALUE)CloseHandle(value);}};
struct EventHandle{EVT_HANDLE value=nullptr;~EventHandle(){if(value)EvtClose(value);}};

struct WindowsCollector::State {
    Config config;std::optional<CpuTimes> previous;
    struct Process{uint64_t created,cpu,elapsed;};std::map<DWORD,Process> processes;
    std::map<std::string,Field> slowFields;std::vector<std::string> slowPorts,slowEvents;
    uint64_t slowAt=0;bool slowReady=false;
    explicit State(Config c):config(std::move(c)){}
    void memory(Snapshot& out,uint64_t now){
        MEMORYSTATUSEX m{};m.dwLength=sizeof(m);
        if(GlobalMemoryStatusEx(&m)){out.fields["system.ram.totalBytes"]=observed(std::to_string(m.ullTotalPhys),"bytes",now);
            out.fields["system.ram.availableBytes"]=observed(std::to_string(m.ullAvailPhys),"bytes",now);
            out.fields["system.ram.usedBytes"]=observed(std::to_string(m.ullTotalPhys-m.ullAvailPhys),"bytes",now);}
        else out.fields["system.ram.usedBytes"]=missing(error(GetLastError()),now);
    }
    void cpu(Snapshot& out,uint64_t now){
        FILETIME i{},k{},u{};out.fields["system.cpu.logicalCount"]=observed(std::to_string(GetActiveProcessorCount(ALL_PROCESSOR_GROUPS)),"count",now);
        if(GetActiveProcessorGroupCount()!=1){out.fields["system.cpu.percent"]=missing("processor_groups",now,"unsupported");previous.reset();return;}
        if(!GetSystemTimes(&i,&k,&u)){out.fields["system.cpu.percent"]=missing(error(GetLastError()),now);previous.reset();return;}
        CpuTimes next{ticks(i),ticks(k),ticks(u)};auto value=previous?cpu_percent(*previous,next):std::optional<double>{};
        out.fields["system.cpu.percent"]=value?observed(number(*value),"%",now):missing(previous?"counter_reset":"baseline_required",now);previous=next;
    }
    void process(Snapshot& out,uint64_t now,DWORD pid){
        auto prefix="process."+std::to_string(pid)+".";Handle h{OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION,FALSE,pid)};
        if(!h.value){DWORD code=GetLastError();out.fields[prefix+"running"]=code==ERROR_INVALID_PARAMETER?observed("false","",now):missing(error(code),now);processes.erase(pid);return;}
        DWORD status=0;if(!GetExitCodeProcess(h.value,&status)){out.fields[prefix+"running"]=missing(error(GetLastError()),now);processes.erase(pid);return;}
        bool alive=status==STILL_ACTIVE;out.fields[prefix+"running"]=observed(alive?"true":"false","",now);
        if(!alive){processes.erase(pid);return;}FILETIME c{},e{},k{},u{};
        if(GetProcessTimes(h.value,&c,&e,&k,&u)){
            uint64_t created=ticks(c),cpuTicks=ticks(k)+ticks(u);out.fields[prefix+"creationTicks"]=observed(quote(std::to_string(created)),"",now);
            auto old=processes.find(pid);std::optional<double> value;
            if(old!=processes.end()&&old->second.created==created&&now>=old->second.elapsed)
                value=process_percent(old->second.cpu,cpuTicks,(now-old->second.elapsed)*10000,GetActiveProcessorCount(ALL_PROCESSOR_GROUPS));
            out.fields[prefix+"cpu.percent"]=value?observed(number(*value),"%",now):missing("baseline_required",now);processes[pid]={created,cpuTicks,now};
        }else{out.fields[prefix+"cpu.percent"]=missing(error(GetLastError()),now);processes.erase(pid);}
        PROCESS_MEMORY_COUNTERS_EX m{};m.cb=sizeof(m);
        if(GetProcessMemoryInfo(h.value,reinterpret_cast<PROCESS_MEMORY_COUNTERS*>(&m),sizeof(m))){
            out.fields[prefix+"workingSetBytes"]=observed(std::to_string(m.WorkingSetSize),"bytes",now);
            out.fields[prefix+"privateCommitBytes"]=observed(std::to_string(m.PrivateUsage),"bytes",now);
        }else out.fields[prefix+"workingSetBytes"]=missing(error(GetLastError()),now);
        out.fields[prefix+"renderFps"]=missing("no_render_source",now,"unsupported");
    }
    void interfaces(Snapshot& out,uint64_t now){
        PMIB_IF_TABLE2 table=nullptr;DWORD code=GetIfTable2(&table);
        if(code!=NO_ERROR){out.fields["network.interfaces"]=missing(error(code),now);return;}
        std::unique_ptr<MIB_IF_TABLE2,decltype(&FreeMibTable)> owned(table,FreeMibTable);
        if(table->NumEntries>64){out.fields["network.interfaces"]=missing("interface_limit",now);return;}
        for(ULONG n=0;n<table->NumEntries;n++){
            const auto& row=table->Table[n];auto id="if:"+std::to_string(row.InterfaceLuid.Value),prefix="network."+std::to_string(row.InterfaceLuid.Value)+".";
            out.fields[prefix+"link"]=observed(quote(row.OperStatus==IfOperStatusUp?"up":row.OperStatus==IfOperStatusDown?"down":"unknown"),"",now);
            out.fields[prefix+"rxBytes"]=observed(std::to_string(row.InOctets),"bytes",now);out.fields[prefix+"txBytes"]=observed(std::to_string(row.OutOctets),"bytes",now);
            out.fields[prefix+"rxErrors"]=observed(std::to_string(row.InErrors),"count",now);out.fields[prefix+"txErrors"]=observed(std::to_string(row.OutErrors),"count",now);
            out.fields[prefix+"speedBitsPerSecond"]=observed(std::to_string(row.TransmitLinkSpeed),"bits/s",now);
            out.ports.push_back("{\"id\":"+quote(id)+",\"label\":"+quote(id)+",\"role\":\"NETWORK\",\"metrics\":{\"link\":"+quote(prefix+"link")+"}}");
        }
    }
    void drive(Snapshot& out,uint64_t now,wchar_t letter){
        wchar_t root[]={letter,L':',L'\\',L'\0'};auto prefix="disk."+std::string(1,char(letter))+".";
        if(GetDriveTypeW(root)!=DRIVE_FIXED){out.fields[prefix+"availableBytes"]=missing("not_fixed_drive",now,"unsupported");return;}
        ULARGE_INTEGER available{},total{},free{};
        if(GetDiskFreeSpaceExW(root,&available,&total,&free)){
            out.fields[prefix+"availableBytes"]=observed(std::to_string(available.QuadPart),"bytes",now);
            out.fields[prefix+"totalBytes"]=observed(std::to_string(total.QuadPart),"bytes",now);
            out.fields[prefix+"freeBytes"]=observed(std::to_string(free.QuadPart),"bytes",now);
        }else out.fields[prefix+"availableBytes"]=missing(error(GetLastError()),now);
    }
    void displays(Snapshot& out,uint64_t now){
        LONG code=ERROR_INSUFFICIENT_BUFFER;
        for(int attempt=0;attempt<3&&code==ERROR_INSUFFICIENT_BUFFER;attempt++){
            UINT32 paths=0,modes=0;code=GetDisplayConfigBufferSizes(QDC_ONLY_ACTIVE_PATHS,&paths,&modes);
            if(code!=ERROR_SUCCESS)break;if(paths>32||modes>256){out.fields["display.paths"]=missing("display_limit",now);return;}
            std::vector<DISPLAYCONFIG_PATH_INFO> p(paths);std::vector<DISPLAYCONFIG_MODE_INFO> m(modes);
            code=QueryDisplayConfig(QDC_ONLY_ACTIVE_PATHS,&paths,p.data(),&modes,m.data(),nullptr);if(code!=ERROR_SUCCESS)continue;
            out.fields["display.activePaths"]=observed(std::to_string(paths),"count",now);
            for(UINT32 i=0;i<paths;i++){
                const auto& target=p[i].targetInfo;auto id="display:"+luid(target.adapterId)+":"+std::to_string(target.id),prefix="display."+luid(target.adapterId)+"."+std::to_string(target.id)+".";
                out.fields[prefix+"configuredActive"]=observed((p[i].flags&DISPLAYCONFIG_PATH_ACTIVE)?"true":"false","",now);
                out.fields[prefix+"targetAvailable"]=observed(target.targetAvailable?"true":"false","",now);
                out.fields[prefix+"refreshNumerator"]=observed(std::to_string(target.refreshRate.Numerator),"",now);
                out.fields[prefix+"refreshDenominator"]=observed(std::to_string(target.refreshRate.Denominator),"",now);
                out.fields[prefix+"genlock"]=missing("no_sync_source",now,"unsupported");
                auto index=p[i].sourceInfo.modeInfoIdx;
                if(index<modes&&m[index].infoType==DISPLAYCONFIG_MODE_INFO_TYPE_SOURCE){out.fields[prefix+"width"]=observed(std::to_string(m[index].sourceMode.width),"px",now);out.fields[prefix+"height"]=observed(std::to_string(m[index].sourceMode.height),"px",now);}
                out.ports.push_back("{\"id\":"+quote(id)+",\"label\":"+quote(id)+",\"role\":\"VIDEO\",\"metrics\":{}}");
            }
            return;
        }
        out.fields["display.paths"]=missing(error(DWORD(code)),now);
    }
    void gpu(Snapshot& out,uint64_t now){
        ComPtr<IDXGIFactory1> factory;HRESULT hr=CreateDXGIFactory1(IID_PPV_ARGS(&factory));
        if(FAILED(hr)){out.fields["gpu.adapters"]=missing("dxgi_unavailable",now);return;}
        for(UINT index=0;index<16;index++){
            ComPtr<IDXGIAdapter1> adapter;hr=factory->EnumAdapters1(index,&adapter);if(hr==DXGI_ERROR_NOT_FOUND)return;
            if(FAILED(hr)){out.fields["gpu.adapters"]=missing("dxgi_enumeration_failed",now);return;}DXGI_ADAPTER_DESC1 desc{};
            if(FAILED(adapter->GetDesc1(&desc)))continue;if(desc.Flags&DXGI_ADAPTER_FLAG_SOFTWARE)continue;
            auto prefix="gpu."+luid(desc.AdapterLuid)+".";
            out.fields[prefix+"dedicatedVideoBytes"]=observed(std::to_string(desc.DedicatedVideoMemory),"bytes",now);
            out.fields[prefix+"vendorId"]=observed(std::to_string(desc.VendorId),"",now);out.fields[prefix+"deviceId"]=observed(std::to_string(desc.DeviceId),"",now);
            LARGE_INTEGER driver{};hr=adapter->CheckInterfaceSupport(__uuidof(IDXGIDevice),&driver);
            if(SUCCEEDED(hr)){auto raw=uint64_t(driver.QuadPart);auto version=std::to_string((raw>>48)&0xffff)+"."+std::to_string((raw>>32)&0xffff)+"."+std::to_string((raw>>16)&0xffff)+"."+std::to_string(raw&0xffff);out.fields[prefix+"driverVersion"]=observed(quote(version),"",now);}
            else out.fields[prefix+"driverVersion"]=missing("dxgi_driver_unavailable",now);
            out.fields[prefix+"utilizationPercent"]=missing("vendor_runtime_unqualified",now,"unsupported");
            out.fields[prefix+"usedVideoBytes"]=missing("vendor_runtime_unqualified",now,"unsupported");
        }
        out.fields["gpu.adapters"]=missing("adapter_limit",now);
    }
    void events(Snapshot& out,uint64_t now){
        EventHandle query{EvtQuery(nullptr,L"System",L"*[System[(Level=1 or Level=2 or Level=3) and TimeCreated[timediff(@SystemTime)<=60000]]]",EvtQueryChannelPath|EvtQueryReverseDirection)};
        if(!query.value){out.fields["events.system"]=missing(error(GetLastError()),now);return;}
        const wchar_t* paths[]={L"Event/System/EventRecordID",L"Event/System/EventID",L"Event/System/Level",L"Event/System/TimeCreated/@SystemTime"};
        EventHandle context{EvtCreateRenderContext(4,paths,EvtRenderContextValues)};
        if(!context.value){out.fields["events.system"]=missing(error(GetLastError()),now);return;}
        std::array<EVT_HANDLE,17> entries{};DWORD returned=0;
        if(!EvtNext(query.value,DWORD(entries.size()),entries.data(),100,0,&returned)){
            DWORD code=GetLastError();if(code!=ERROR_NO_MORE_ITEMS){out.fields["events.system"]=missing(error(code),now);return;}
        }
        unsigned decodeFailures=0;
        for(DWORD i=0;i<returned;i++){
            EventHandle entry{entries[i]};if(i==16)continue;DWORD needed=0,count=0;
            std::array<EVT_VARIANT,4> values{};
            if(!EvtRender(context.value,entry.value,EvtRenderEventValues,DWORD(sizeof(values)),values.data(),&needed,&count)||count!=4){decodeFailures++;continue;}
            if(values[0].Type!=EvtVarTypeUInt64||values[1].Type!=EvtVarTypeUInt16||values[2].Type!=EvtVarTypeByte||values[3].Type!=EvtVarTypeFileTime){decodeFailures++;continue;}
            out.events.push_back("{\"recordId\":"+quote(std::to_string(values[0].UInt64Val))+",\"eventId\":"+std::to_string(values[1].UInt16Val)+",\"level\":"+std::to_string(values[2].ByteVal)+",\"fileTime\":"+quote(std::to_string(values[3].FileTimeVal))+"}");
        }
        out.fields["events.sampledCount"]=observed(std::to_string(out.events.size()),"count",now);
        out.fields["events.decodeFailures"]=observed(std::to_string(decodeFailures),"count",now);
        if(decodeFailures)out.fields["events.system"]=missing("event_decode_failed",now);
        out.fields["events.truncated"]=observed(returned>16?"true":"false","",now);
    }
};
WindowsCollector::WindowsCollector(Config c):state(std::make_unique<State>(std::move(c))){}
WindowsCollector::~WindowsCollector()=default;
Snapshot WindowsCollector::collect(uint64_t now){
    Snapshot out;state->cpu(out,now);state->memory(out,now);
    for(auto pid:state->config.pids)state->process(out,now,pid);
    if(!state->slowReady||now-state->slowAt>=5000){
        Snapshot slow;if(state->config.interfaces)state->interfaces(slow,now);if(state->config.displays)state->displays(slow,now);
        if(state->config.gpu)state->gpu(slow,now);if(state->config.events)state->events(slow,now);
        for(auto drive:state->config.drives)state->drive(slow,now,drive);
        state->slowFields=std::move(slow.fields);state->slowPorts=std::move(slow.ports);state->slowEvents=std::move(slow.events);state->slowAt=now;state->slowReady=true;
    }
    out.fields.insert(state->slowFields.begin(),state->slowFields.end());out.ports=state->slowPorts;out.events=state->slowEvents;return out;
}
}
