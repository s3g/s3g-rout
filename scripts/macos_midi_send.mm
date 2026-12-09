#import <Foundation/Foundation.h>
#import <CoreMIDI/CoreMIDI.h>

#include <cstdio>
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
} // namespace

int main() {
    @autoreleasepool {
        MIDIClientRef client = 0;
        MIDIPortRef port = 0;
        if (MIDIClientCreate(CFSTR("s3g MIDI XY sender"), nullptr, nullptr, &client)
                        != noErr
                || MIDIOutputPortCreate(client, CFSTR("s3g MIDI XY output"), &port)
                        != noErr) {
            std::fprintf(stderr, "Could not create CoreMIDI output\n");
            return 1;
        }

        MIDIEndpointRef destination = 0;
        for (ItemCount index = 0; index < MIDIGetNumberOfDestinations(); ++index) {
            MIDIEndpointRef candidate = MIDIGetDestination(index);
            if (endpointName(candidate).find("SAMSUNG_Android") != std::string::npos) {
                destination = candidate;
                break;
            }
        }
        if (destination == 0) {
            std::fprintf(stderr, "SAMSUNG_Android MIDI destination not available\n");
            MIDIPortDispose(port);
            MIDIClientDispose(client);
            return 1;
        }

        const std::string destinationName = endpointName(destination);
        const Byte message[] = {0xB0, 0x76, 0x55};
        MIDIPacketList packets {};
        MIDIPacket* packet = MIDIPacketListInit(&packets);
        packet = MIDIPacketListAdd(&packets, sizeof(packets), packet, 0,
                sizeof(message), message);
        const OSStatus result = packet == nullptr
                ? static_cast<OSStatus>(-1)
                : MIDISend(port, destination, &packets);

        MIDIPortDispose(port);
        MIDIClientDispose(client);
        if (result != noErr) {
            std::fprintf(stderr, "CoreMIDI send failed: %d\n", result);
            return 2;
        }
        std::printf("SENT B0 76 55 to %s\n", destinationName.c_str());
        return 0;
    }
}
