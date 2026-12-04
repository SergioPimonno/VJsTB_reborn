#pragma once
#include "metrics.h"
#include <memory>
namespace ave {
class WindowsCollector {
    struct State;
    std::unique_ptr<State> state;
public:
    explicit WindowsCollector(Config config);
    ~WindowsCollector();
    WindowsCollector(const WindowsCollector&)=delete;
    WindowsCollector& operator=(const WindowsCollector&)=delete;
    Snapshot collect(uint64_t elapsedMs);
};
std::string utc_now();
std::string new_run_id();
}
