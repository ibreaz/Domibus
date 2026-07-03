export function getBackendPluginDisplayName(name: string): string {
  switch (name) {
    case 'domibusRestPlugin':
      return 'REST Plugin';
    case 'backendWSPlugin':
      return 'WS Plugin';
    case 'backendFSPlugin':
      return 'FS Plugin';
    case 'Jms':
      return 'JMS Plugin';
    default:
      return name;
  }
}
