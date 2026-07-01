export function getBackendPluginDisplayName(name: string): string {
  switch (name) {
    case 'domibusRestPlugin':
      return 'Rest Plugin';
    case 'backendWSPlugin':
      return 'Ws Plugin';
    case 'backendFSPlugin':
      return 'Fs Plugin';
    case 'Jms':
      return 'Jms Plugin';
    default:
      return name;
  }
}