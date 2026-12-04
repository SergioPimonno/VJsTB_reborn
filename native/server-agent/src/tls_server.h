#pragma once
#include "metrics.h"
#include <functional>
namespace ave {
struct ServerConfig {std::wstring identityDirectory;std::string bindAddress;unsigned short port=0;std::vector<std::string> allowedPeers;};
// Explicit native service mode only. No listener or credentials during ordinary construction.
void serve_tls(const Config&,const ServerConfig&,void* stopEvent);
}
