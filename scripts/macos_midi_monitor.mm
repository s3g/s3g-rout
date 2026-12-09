#import <Foundation/Foundation.h>
#import <CoreMIDI/CoreMIDI.h>

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>

namespace {
std::string endpointName(MIDIObjectRef object) {
    CFStringRef value = nullptr;
    if (MIDIObjectGetStringProperty(object, kMIDIPropertyDisplayName, &value) != noErr
            || value == nullptr) {
        return {};
    }
    char text[512] {};
    CFStringGetCString(value, text, sizeof(text), kCFStringEncodingUTF8);
    CFRelease(value);
    return text;
}

SInt32 endpointInteger(MIDIObjectRef object, CFStringRef property, SInt32 fallback) {
    SInt32 value = fallback;
    MIDIObjectGetIntegerProperty(object, property, &value);
    return value;
}

struct Capture {
    size_t packets = 0;
};

void receive(const MIDIPacketList* list, void* context, void*) {
    auto& capture = *static_cast<Capture*>(context);
    const MIDIPacket* packet = &list->packet[0];
    for (UInt32 index = 0; index < list->numPackets;
            ++index, packet = MIDIPacketNext(packet)) {
        ++capture.packets;
        std::printf("MIDI");
        for (UInt16 byte = 0; byte < packet->length; ++byte) {
            std::printf(" %02X", packet->data[byte]);
        }
        std::printf("\n");
    }
    std::fflush(stdout);
}
} // namespace

int main(int argc, char** argv) {
    @autoreleasepool {
        const double seconds = argc == 2 ? std::strtod(argv[1], nullptr) : 5.0;
        MIDIClientRef client = 0;
        MIDIPortRef port = 0;
        Capture capture;

        if (MIDIClientCreate(CFSTR("s3g MIDI XY test"), nullptr, nullptr, &client)
                != noErr) {
            std::fprintf(stderr, "Could not create CoreMIDI client\n");
            return 1;
        }
        if (MIDIInputPortCreate(client, CFSTR("s3g MIDI XY input"), receive,
                &capture, &port) != noErr) {
            std::fprintf(stderr, "Could not create CoreMIDI input port\n");
            MIDIClientDispose(client);
            return 1;
        }

        MIDIEndpointRef source = 0;
        std::printf("SOURCES %lu\n", static_cast<unsigned long>(MIDIGetNumberOfSources()));
        for (ItemCount index = 0; index < MIDIGetNumberOfSources(); ++index) {
            MIDIEndpointRef candidate = MIDIGetSource(index);
            const std::string name = endpointName(candidate);
            const SInt32 offline = endpointInteger(candidate, kMIDIPropertyOffline, 0);
            const SInt32 uniqueID = endpointInteger(candidate, kMIDIPropertyUniqueID, 0);
            std::printf("SOURCE[%lu] %s online=%s id=%d\n",
                    static_cast<unsigned long>(index), name.c_str(),
                    offline == 0 ? "yes" : "no", uniqueID);
            if (source == 0 && offline == 0
                    && name.find("SAMSUNG_Android") != std::string::npos) {
                source = candidate;
            }
        }
        if (source == 0 || MIDIPortConnectSource(port, source, nullptr) != noErr) {
            std::fprintf(stderr, "SAMSUNG_Android MIDI source not available\n");
            MIDIPortDispose(port);
            MIDIClientDispose(client);
            return 1;
        }

        std::printf("CAPTURE %.1f seconds\n", seconds);
        std::fflush(stdout);
        const auto deadline = std::chrono::steady_clock::now()
                + std::chrono::duration<double>(seconds);
        while (std::chrono::steady_clock::now() < deadline) {
            CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.05, false);
        }

        MIDIPortDisconnectSource(port, source);
        MIDIPortDispose(port);
        MIDIClientDispose(client);
        std::printf("PACKETS %zu\n", capture.packets);
        return capture.packets > 0 ? 0 : 2;
    }
}
