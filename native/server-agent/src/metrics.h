#pragma once
#include <cmath>
#include <cstdint>
#include <iomanip>
#include <limits>
#include <map>
#include <optional>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>

namespace ave {
inline std::string quote(const std::string& value) {
    std::ostringstream out; out << '"';
    for (unsigned char c : value) {
        switch(c) { case '"': out << "\\\""; break; case '\\': out << "\\\\"; break;
        case '\n': out << "\\n"; break; case '\r': out << "\\r"; break; case '\t': out << "\\t"; break;
        default: if(c<32) out << "\\u00" << std::hex << std::setw(2) << std::setfill('0') << unsigned(c) << std::dec;
                 else out << char(c); }
    }
    return out.str()+'"';
}
inline std::string number(double value) {
    if(!std::isfinite(value)) throw std::invalid_argument("Nonfinite measurement");
    std::ostringstream out; out.imbue(std::locale::classic()); out << std::setprecision(12) << value; return out.str();
}
struct CpuTimes { uint64_t idle=0, kernel=0, user=0; };
inline std::optional<double> cpu_percent(const CpuTimes& old, const CpuTimes& now) {
    if(now.idle<old.idle || now.kernel<old.kernel || now.user<old.user) return {};
    auto k=now.kernel-old.kernel,u=now.user-old.user,i=now.idle-old.idle;
    if(k>std::numeric_limits<uint64_t>::max()-u || k+u==0 || i>k+u) return {};
    return 100.0*double(k+u-i)/double(k+u);
}
inline std::optional<double> process_percent(uint64_t oldCpu,uint64_t newCpu,uint64_t elapsed100ns,unsigned cpus) {
    if(newCpu<oldCpu || !elapsed100ns || !cpus) return {};
    double value=100.0*double(newCpu-oldCpu)/double(elapsed100ns)/cpus;
    if(value>100.01) return {}; // Reset/hotplug/invalid observation, not an asserted 100%.
    return std::min(value,100.0);
}
struct Field {
    std::string value="null",unit,quality="unknown",reason="unavailable";
    uint64_t sampledMs=0;
    std::string json(unsigned ttlMs) const { return "{\"value\":"+value+",\"unit\":"+(unit.empty()?"null":quote(unit))+",\"quality\":"+quote(quality)+
        ",\"reasonCode\":"+(reason.empty()?"null":quote(reason))+",\"sampledElapsedMs\":"+std::to_string(sampledMs)+",\"ttlMs\":"+std::to_string(ttlMs)+"}"; }
};
struct Config {
    std::string id;
    unsigned intervalMs=1000,samples=1;
    std::vector<unsigned long> pids;
    std::vector<wchar_t> drives;
    bool interfaces=false,displays=false,gpu=false,events=false;
};
struct Snapshot {
    std::map<std::string,Field> fields;
    std::vector<std::string> ports;
    std::vector<std::string> events;
    std::string json(const Config& config,const std::string& run,uint64_t sequence,uint64_t elapsedMs,
                     const std::string& wall,double collectionMs) const {
        if(fields.size()>1024||ports.size()>128||events.size()>32) throw std::runtime_error("Snapshot bound");
        std::string out="{\"schemaVersion\":1,\"agentVersion\":\"0.0.0\",\"agentId\":"+quote(config.id)+",\"runId\":"+quote(run)+
          ",\"sequence\":"+std::to_string(sequence)+",\"sampleIntervalMs\":"+std::to_string(config.intervalMs)+",\"elapsedMs\":"+std::to_string(elapsedMs)+",\"wallTime\":"+quote(wall)+
          ",\"collectionMs\":"+number(collectionMs)+",\"fields\":{";
        bool first=true;for(const auto& [key,value]:fields){if(!first)out+=',';first=false;
            bool fast=key.starts_with("system.")||key.starts_with("process.");
            out+=quote(key)+':'+value.json(3*std::max(config.intervalMs,fast?1000u:5000u));}
        out+="},\"ports\":[";first=true;for(const auto& port:ports){if(!first)out+=',';first=false;out+=port;}
        out+="],\"events\":[";first=true;for(const auto& event:events){if(!first)out+=',';first=false;out+=event;}
        out+="]}";if(out.size()>512*1024)throw std::runtime_error("Snapshot bytes bound");return out;
    }
};
}
