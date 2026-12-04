#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#define SECURITY_WIN32
#define SCHANNEL_USE_BLACKLISTS
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <winternl.h>
#include <security.h>
#include <schannel.h>
#include <wincrypt.h>
#include <aclapi.h>
#include "tls_server.h"
#include "windows_collector.h"
#include <array>
#include <iostream>
#include <filesystem>

namespace ave {
namespace {
struct Socket {SOCKET value=INVALID_SOCKET;~Socket(){if(value!=INVALID_SOCKET){shutdown(value,SD_BOTH);closesocket(value);}}};
struct Winsock {Winsock(){WSADATA data{};if(WSAStartup(MAKEWORD(2,2),&data))throw std::runtime_error("winsock_failed");}~Winsock(){WSACleanup();}};
struct File {HANDLE value=INVALID_HANDLE_VALUE;~File(){if(value!=INVALID_HANDLE_VALUE)CloseHandle(value);}};
struct Local {void* value=nullptr;~Local(){if(value)LocalFree(value);}};
static bool stopped(HANDLE stop){return WaitForSingleObject(stop,0)==WAIT_OBJECT_0;}
static void deadline(uint64_t until,HANDLE stop){if(stopped(stop)||GetTickCount64()>=until)throw std::runtime_error("connection_timeout");}
static std::vector<unsigned char> private_file(const std::filesystem::path& path,size_t limit){
    File file{CreateFileW(path.c_str(),GENERIC_READ|READ_CONTROL,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr)};
    if(file.value==INVALID_HANDLE_VALUE)throw std::runtime_error("identity_file_unavailable");
    BY_HANDLE_FILE_INFORMATION info{};if(!GetFileInformationByHandle(file.value,&info)||info.dwFileAttributes&FILE_ATTRIBUTE_REPARSE_POINT||info.nFileSizeHigh||info.nFileSizeLow>limit)throw std::runtime_error("invalid_identity_file");
    PSECURITY_DESCRIPTOR descriptor=nullptr;PACL acl=nullptr;PSID owner=nullptr;
    DWORD status=GetSecurityInfo(file.value,SE_FILE_OBJECT,OWNER_SECURITY_INFORMATION|DACL_SECURITY_INFORMATION,&owner,nullptr,&acl,nullptr,&descriptor);Local allocated{descriptor};
    if(status!=ERROR_SUCCESS||!acl)throw std::runtime_error("identity_acl_required");
    HANDLE rawToken=nullptr;if(!OpenProcessToken(GetCurrentProcess(),TOKEN_QUERY,&rawToken))throw std::runtime_error("identity_user_unavailable");File token{rawToken};
    DWORD needed=0;GetTokenInformation(token.value,TokenUser,nullptr,0,&needed);std::vector<unsigned char> user(needed);
    if(!GetTokenInformation(token.value,TokenUser,user.data(),needed,&needed))throw std::runtime_error("identity_user_unavailable");
    PSID own=reinterpret_cast<TOKEN_USER*>(user.data())->User.Sid;
    for(DWORD i=0;i<acl->AceCount;i++){
        void* raw=nullptr;if(!GetAce(acl,i,&raw))throw std::runtime_error("identity_acl_invalid");auto header=static_cast<ACE_HEADER*>(raw);
        if(header->AceType==ACCESS_DENIED_ACE_TYPE)continue;
        if(header->AceType!=ACCESS_ALLOWED_ACE_TYPE)throw std::runtime_error("identity_acl_complex");
        auto ace=static_cast<ACCESS_ALLOWED_ACE*>(raw);PSID sid=&ace->SidStart;
        if(!EqualSid(sid,own)&&!IsWellKnownSid(sid,WinLocalSystemSid)&&!IsWellKnownSid(sid,WinBuiltinAdministratorsSid))throw std::runtime_error("identity_acl_too_broad");
    }
    if(!EqualSid(owner,own)&&!IsWellKnownSid(owner,WinLocalSystemSid)&&!IsWellKnownSid(owner,WinBuiltinAdministratorsSid))throw std::runtime_error("identity_owner_invalid");
    std::vector<unsigned char> bytes(info.nFileSizeLow);DWORD count=0;if(!ReadFile(file.value,bytes.data(),DWORD(bytes.size()),&count,nullptr)||count!=bytes.size())throw std::runtime_error("identity_read_failed");return bytes;
}
static std::string hex_secret(std::vector<unsigned char>& bytes){
    while(!bytes.empty()&&(bytes.back()=='\n'||bytes.back()=='\r'))bytes.pop_back();
    if(bytes.size()!=64)throw std::runtime_error("identity_secret_invalid");
    for(auto c:bytes)if(!((c>='0'&&c<='9')||(c>='a'&&c<='f')))throw std::runtime_error("identity_secret_invalid");
    return std::string(bytes.begin(),bytes.end());
}
struct Credentials {
    HCERTSTORE store=nullptr;PCCERT_CONTEXT certificate=nullptr;CredHandle credential{};bool acquired=false;std::string token;
    explicit Credentials(const std::wstring& directory){
        try{
            auto fingerprint=private_file(std::filesystem::path(directory)/L"certificate.sha256",66);auto expected=hex_secret(fingerprint);
            auto secret=private_file(std::filesystem::path(directory)/L"client.token",66);token=hex_secret(secret);
            SecureZeroMemory(secret.data(),secret.size());
            // Schannel needs a persistent user key. Explicit provisioning owns this dedicated
            // non-trust store; serving only opens it read-only and never imports or creates keys.
            store=CertOpenStore(CERT_STORE_PROV_SYSTEM_W,0,0,CERT_SYSTEM_STORE_CURRENT_USER|CERT_STORE_OPEN_EXISTING_FLAG|CERT_STORE_READONLY_FLAG,L"AVE_ServerAgent");
            if(!store)throw std::runtime_error("identity_store_unavailable");
            PCCERT_CONTEXT candidate=nullptr;
            while((candidate=CertEnumCertificatesInStore(store,candidate))!=nullptr){
                std::array<unsigned char,32> hash{};DWORD length=DWORD(hash.size());
                if(!CryptHashCertificate2(L"SHA256",0,nullptr,candidate->pbCertEncoded,candidate->cbCertEncoded,hash.data(),&length)||length!=hash.size())continue;
                const char* digits="0123456789abcdef";std::string actual;for(auto b:hash){actual+=digits[b>>4];actual+=digits[b&15];}
                if(actual==expected){certificate=CertDuplicateCertificateContext(candidate);CertFreeCertificateContext(candidate);break;}
            }
            if(!certificate||CertVerifyTimeValidity(nullptr,certificate->pCertInfo)!=0)throw std::runtime_error("identity_certificate_invalid");
            TLS_PARAMETERS tls{};tls.grbitDisabledProtocols=SP_PROT_SSL2|SP_PROT_SSL3|SP_PROT_TLS1_0|SP_PROT_TLS1_1|SP_PROT_DTLS1_0|SP_PROT_DTLS1_2;
            SCH_CREDENTIALS config{};config.dwVersion=SCH_CREDENTIALS_VERSION;config.cCreds=1;config.paCred=&certificate;config.dwFlags=SCH_USE_STRONG_CRYPTO|SCH_CRED_NO_SYSTEM_MAPPER;config.cTlsParameters=1;config.pTlsParameters=&tls;
            TimeStamp expiry{};SECURITY_STATUS result=AcquireCredentialsHandleW(nullptr,const_cast<wchar_t*>(UNISP_NAME_W),SECPKG_CRED_INBOUND,nullptr,&config,nullptr,nullptr,&credential,&expiry);
            if(result!=SEC_E_OK)throw std::runtime_error("tls_credentials_failed_"+std::to_string(uint32_t(result)));acquired=true;
        }catch(...){clear();throw;}
    }
    void clear(){if(acquired){FreeCredentialsHandle(&credential);acquired=false;}if(certificate){CertFreeCertificateContext(certificate);certificate=nullptr;}if(store){CertCloseStore(store,0);store=nullptr;}if(!token.empty())SecureZeroMemory(token.data(),token.size());}
    ~Credentials(){clear();}
};
class TlsStream {
    SOCKET socket;HANDLE stop;CtxtHandle context{};bool initialized=false;SecPkgContext_StreamSizes sizes{};
    std::vector<char> encrypted;std::string plain;
    void receive(uint64_t until){
        for(;;){
            deadline(until,stop);if(encrypted.size()>=65536)throw std::runtime_error("tls_buffer_limit");
            std::array<char,16384> bytes{};int n=recv(socket,bytes.data(),int(std::min<size_t>(bytes.size(),65536-encrypted.size())),0);
            if(n<0&&WSAGetLastError()==WSAETIMEDOUT)continue;
            if(n<=0)throw std::runtime_error("connection_closed");encrypted.insert(encrypted.end(),bytes.data(),bytes.data()+n);return;
        }
    }
    void send_bytes(const char* data,size_t count,uint64_t until){
        while(count){deadline(until,stop);int n=send(socket,data,int(count),0);if(n<=0)throw std::runtime_error("connection_closed");data+=n;count-=n;}
    }
    void extra(const SecBuffer* buffers,size_t count){
        size_t remain=0;for(size_t i=0;i<count;i++)if(buffers[i].BufferType==SECBUFFER_EXTRA)remain=buffers[i].cbBuffer;
        if(remain>encrypted.size())throw std::runtime_error("tls_extra_invalid");
        if(remain)encrypted.erase(encrypted.begin(),encrypted.end()-remain);else encrypted.clear();
    }
public:
    TlsStream(SOCKET sock,HANDLE stoppedEvent):socket(sock),stop(stoppedEvent){SecInvalidateHandle(&context);}
    ~TlsStream(){if(SecIsValidHandle(&context))DeleteSecurityContext(&context);if(!plain.empty())SecureZeroMemory(plain.data(),plain.size());}
    void handshake(Credentials& credentials){
        uint64_t until=GetTickCount64()+5000;receive(until);
        for(;;){
            deadline(until,stop);SecBuffer in[2]={{ULONG(encrypted.size()),SECBUFFER_TOKEN,encrypted.data()},{0,SECBUFFER_EMPTY,nullptr}};SecBufferDesc input{SECBUFFER_VERSION,2,in};
            SecBuffer out{0,SECBUFFER_TOKEN,nullptr};SecBufferDesc output{SECBUFFER_VERSION,1,&out};ULONG attributes=0;TimeStamp expiry{};
            auto status=AcceptSecurityContext(&credentials.credential,initialized?&context:nullptr,&input,ASC_REQ_STREAM|ASC_REQ_CONFIDENTIALITY|ASC_REQ_REPLAY_DETECT|ASC_REQ_SEQUENCE_DETECT|ASC_REQ_ALLOCATE_MEMORY,SECURITY_NATIVE_DREP,&context,&output,&attributes,&expiry);
            if(status==SEC_E_OK||status==SEC_I_CONTINUE_NEEDED)initialized=true;
            if(out.pvBuffer){try{if(out.cbBuffer)send_bytes(static_cast<char*>(out.pvBuffer),out.cbBuffer,until);}catch(...){FreeContextBuffer(out.pvBuffer);throw;}FreeContextBuffer(out.pvBuffer);}
            if(status==SEC_E_INCOMPLETE_MESSAGE){receive(until);continue;}
            if(status!=SEC_E_OK&&status!=SEC_I_CONTINUE_NEEDED)throw std::runtime_error("tls_handshake_failed");
            extra(in,2);
            if(status==SEC_E_OK){
                if(!(attributes&ASC_RET_CONFIDENTIALITY)||QueryContextAttributesW(&context,SECPKG_ATTR_STREAM_SIZES,&sizes)!=SEC_E_OK)throw std::runtime_error("tls_stream_failed");
                SecPkgContext_ConnectionInfo info{};if(QueryContextAttributesW(&context,SECPKG_ATTR_CONNECTION_INFO,&info)!=SEC_E_OK||!(info.dwProtocol&(SP_PROT_TLS1_2_SERVER|SP_PROT_TLS1_3_SERVER)))throw std::runtime_error("tls_version_rejected");return;
            }
            if(encrypted.empty())receive(until);
        }
    }
    std::string line(size_t limit){
        uint64_t until=GetTickCount64()+5000;
        for(;;){
            auto newline=plain.find('\n');if(newline!=std::string::npos){if(newline>limit)throw std::runtime_error("request_limit");auto value=plain.substr(0,newline);plain.erase(0,newline+1);return value;}
            if(plain.size()>limit)throw std::runtime_error("request_limit");deadline(until,stop);if(encrypted.empty())receive(until);
            SecBuffer buffers[4]={{ULONG(encrypted.size()),SECBUFFER_DATA,encrypted.data()},{0,SECBUFFER_EMPTY,nullptr},{0,SECBUFFER_EMPTY,nullptr},{0,SECBUFFER_EMPTY,nullptr}};
            SecBufferDesc message{SECBUFFER_VERSION,4,buffers};ULONG quality=0;auto status=DecryptMessage(&context,&message,0,&quality);
            if(status==SEC_E_INCOMPLETE_MESSAGE){receive(until);continue;}if(status!=SEC_E_OK)throw std::runtime_error("tls_read_failed");
            for(const auto& buffer:buffers)if(buffer.BufferType==SECBUFFER_DATA){if(plain.size()+buffer.cbBuffer>256)throw std::runtime_error("request_buffer_limit");plain.append(static_cast<char*>(buffer.pvBuffer),buffer.cbBuffer);}
            extra(buffers,4);
        }
    }
    void write(const std::string& value){
        size_t position=0;uint64_t until=GetTickCount64()+5000;
        while(position<value.size()){
            ULONG count=ULONG(std::min<size_t>(sizes.cbMaximumMessage,value.size()-position));std::vector<char> bytes(sizes.cbHeader+count+sizes.cbTrailer);
            memcpy(bytes.data()+sizes.cbHeader,value.data()+position,count);
            SecBuffer buffers[4]={{sizes.cbHeader,SECBUFFER_STREAM_HEADER,bytes.data()},{count,SECBUFFER_DATA,bytes.data()+sizes.cbHeader},{sizes.cbTrailer,SECBUFFER_STREAM_TRAILER,bytes.data()+sizes.cbHeader+count},{0,SECBUFFER_EMPTY,nullptr}};
            SecBufferDesc message{SECBUFFER_VERSION,4,buffers};if(EncryptMessage(&context,0,&message,0)!=SEC_E_OK)throw std::runtime_error("tls_write_failed");
            for(unsigned i=0;i<3;i++)send_bytes(static_cast<char*>(buffers[i].pvBuffer),buffers[i].cbBuffer,until);position+=count;
        }
    }
};
static unsigned long address(const std::string& text){IN_ADDR value{};if(InetPtonA(AF_INET,text.c_str(),&value)!=1||value.S_un.S_addr==INADDR_ANY||value.S_un.S_addr==INADDR_BROADCAST||(ntohl(value.S_un.S_addr)>>28)>=14)throw std::invalid_argument("explicit_unicast_ipv4_required");return value.S_un.S_addr;}
static bool same_token(const std::string& input,const std::string& token){if(input.size()!=token.size())return false;unsigned char result=0;for(size_t i=0;i<token.size();i++)result|=static_cast<unsigned char>(input[i]^token[i]);return result==0;}
}
void serve_tls(const Config& config,const ServerConfig& server,void* stopEvent){
    HANDLE stop=static_cast<HANDLE>(stopEvent);Winsock winsock;auto bindIp=address(server.bindAddress);
    if(server.allowedPeers.empty()||server.allowedPeers.size()>8)throw std::invalid_argument("explicit_allowed_peers_required");
    if(server.port==0&&bindIp!=htonl(INADDR_LOOPBACK))throw std::invalid_argument("explicit_port_required");std::vector<unsigned long> peers;for(const auto& ip:server.allowedPeers)peers.push_back(address(ip));
    Credentials credentials(server.identityDirectory);Socket listener{socket(AF_INET,SOCK_STREAM,IPPROTO_TCP)};
    if(listener.value==INVALID_SOCKET)throw std::runtime_error("listener_failed");BOOL exclusive=TRUE;
    if(setsockopt(listener.value,SOL_SOCKET,SO_EXCLUSIVEADDRUSE,reinterpret_cast<char*>(&exclusive),sizeof(exclusive)))throw std::runtime_error("listener_policy_failed");
    sockaddr_in local{};local.sin_family=AF_INET;local.sin_addr.S_un.S_addr=bindIp;local.sin_port=htons(server.port);
    if(bind(listener.value,reinterpret_cast<sockaddr*>(&local),sizeof(local))||listen(listener.value,4))throw std::runtime_error("management_bind_failed");
    int localSize=sizeof(local);getsockname(listener.value,reinterpret_cast<sockaddr*>(&local),&localSize);
    std::cout<<"{\"listening\":true,\"port\":"<<ntohs(local.sin_port)<<"}\n"<<std::flush;
    WindowsCollector collector(config);auto run=new_run_id();uint64_t began=GetTickCount64(),sequence=0,last=0,lastReply=0;Snapshot cached;double collectionMs=0;
    while(!stopped(stop)){
        fd_set read;FD_ZERO(&read);FD_SET(listener.value,&read);timeval wait{0,200000};int ready=select(0,&read,nullptr,nullptr,&wait);
        if(ready<0)throw std::runtime_error("listener_read_failed");if(!ready)continue;
        sockaddr_in remote{};int remoteSize=sizeof(remote);Socket client{accept(listener.value,reinterpret_cast<sockaddr*>(&remote),&remoteSize)};
        if(client.value==INVALID_SOCKET)continue;if(std::find(peers.begin(),peers.end(),remote.sin_addr.S_un.S_addr)==peers.end())continue;
        DWORD timeout=1000;
        if(setsockopt(client.value,SOL_SOCKET,SO_RCVTIMEO,reinterpret_cast<char*>(&timeout),sizeof(timeout))||setsockopt(client.value,SOL_SOCKET,SO_SNDTIMEO,reinterpret_cast<char*>(&timeout),sizeof(timeout)))continue;
        try{
            TlsStream tls(client.value,stop);tls.handshake(credentials);auto auth=tls.line(76);
            if(!auth.starts_with("AVE-AGENT/1 ")||!same_token(auth.substr(12),credentials.token)){SecureZeroMemory(auth.data(),auth.size());continue;}SecureZeroMemory(auth.data(),auth.size());tls.write("OK\n");
            while(!stopped(stop)){
                if(tls.line(16)!="SNAPSHOT")break;uint64_t now=GetTickCount64();
                if(now-lastReply<250&&WaitForSingleObject(stop,DWORD(250-(now-lastReply)))==WAIT_OBJECT_0)break;
                now=GetTickCount64();if(!sequence||now-last>=config.intervalMs){cached=collector.collect(now-began);collectionMs=double(GetTickCount64()-now);++sequence;last=now;}
                // Reply clock advances even for a cached sample, preserving its true source age.
                tls.write(cached.json(config,run,sequence,GetTickCount64()-began,utc_now(),collectionMs)+"\n");lastReply=GetTickCount64();
            }
        }catch(const std::exception&){/* Per-connection failures close without revealing token or OS data. */}
    }
}
}
