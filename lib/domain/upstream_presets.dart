import '../core/bridge/elook_api.g.dart';

class UpstreamPreset {
  const UpstreamPreset({
    required this.name,
    required this.type,
    required this.endpoint,
  });

  final String name;
  final UpstreamType type;
  final String endpoint;

  String get label => '$name · $endpoint';
}

const upstreamPresets = <UpstreamPreset>[
  UpstreamPreset(
    name: 'Cloudflare',
    type: UpstreamType.doh,
    endpoint: 'https://1.1.1.1/dns-query',
  ),
  UpstreamPreset(
    name: 'Quad9',
    type: UpstreamType.doh,
    endpoint: 'https://dns.quad9.net/dns-query',
  ),
  UpstreamPreset(
    name: 'Google',
    type: UpstreamType.doh,
    endpoint: 'https://dns.google/dns-query',
  ),
  UpstreamPreset(
    name: 'Cloudflare',
    type: UpstreamType.dot,
    endpoint: '1.1.1.1:853',
  ),
  UpstreamPreset(
    name: 'Quad9',
    type: UpstreamType.dot,
    endpoint: '9.9.9.9:853',
  ),
  UpstreamPreset(
    name: 'Google',
    type: UpstreamType.dot,
    endpoint: 'dns.google:853',
  ),
  UpstreamPreset(
    name: 'Cloudflare',
    type: UpstreamType.udp,
    endpoint: '1.1.1.1:53',
  ),
  UpstreamPreset(name: 'Quad9', type: UpstreamType.udp, endpoint: '9.9.9.9:53'),
  UpstreamPreset(
    name: 'Google',
    type: UpstreamType.udp,
    endpoint: '8.8.8.8:53',
  ),
];

List<UpstreamPreset> presetsFor(UpstreamType type) =>
    upstreamPresets.where((preset) => preset.type == type).toList();

String defaultEndpointFor(UpstreamType type) => switch (type) {
  UpstreamType.doh => 'https://1.1.1.1/dns-query',
  UpstreamType.dot => '1.1.1.1:853',
  UpstreamType.udp => '1.1.1.1:53',
};
