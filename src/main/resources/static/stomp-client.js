/**
 * Cliente STOMP 1.2 minimalista sobre WebSocket nativo (sem dependências externas/CDN).
 * Suporta: CONNECT com header Authorization Bearer JWT, SUBSCRIBE, UNSUBSCRIBE, SEND, DISCONNECT.
 */
(() => {
  'use strict';

  function encodeFrame(command, headers = {}, body = '') {
    let out = `${command}\n`;
    for (const [k, v] of Object.entries(headers)) {
      if (v !== undefined && v !== null) {
        out += `${k}:${String(v)}\n`;
      }
    }
    out += `\n${body}\x00`;
    return out;
  }

  function parseFrames(raw) {
    const frames = [];
    const chunks = raw.split('\x00');
    for (const chunk of chunks) {
      const trimmed = chunk.replace(/^\r?\n+/, '');
      if (!trimmed) continue;

      const sepIndex = trimmed.indexOf('\n\n');
      const headerBlock = sepIndex >= 0 ? trimmed.slice(0, sepIndex) : trimmed;
      const body = sepIndex >= 0 ? trimmed.slice(sepIndex + 2) : '';
      const lines = headerBlock.split(/\r?\n/);
      const command = lines.shift();
      if (!command) continue;

      const headers = {};
      for (const line of lines) {
        const colon = line.indexOf(':');
        if (colon > 0) {
          headers[line.slice(0, colon)] = line.slice(colon + 1);
        }
      }
      frames.push({ command, headers, body });
    }
    return frames;
  }

  class MiniStompClient {
    constructor(url) {
      this.url = url;
      this.ws = null;
      this.connected = false;
      this.subSeq = 0;
      this.subscriptions = new Map();
    }

    connect(jwtToken, onConnected, onError) {
      this.disconnect();

      const ws = new WebSocket(this.url);
      this.ws = ws;

      ws.addEventListener('open', () => {
        ws.send(encodeFrame('CONNECT', {
          'accept-version': '1.2',
          'heart-beat': '0,0',
          'Authorization': `Bearer ${jwtToken}`
        }));
      });

      ws.addEventListener('message', (event) => {
        if (typeof event.data !== 'string') return;
        for (const frame of parseFrames(event.data)) {
          if (frame.command === 'CONNECTED') {
            this.connected = true;
            if (typeof onConnected === 'function') onConnected(frame);
          } else if (frame.command === 'MESSAGE') {
            const subId = frame.headers['subscription'];
            const entry = this.subscriptions.get(subId);
            if (entry && typeof entry.callback === 'function') {
              entry.callback(frame);
            }
          } else if (frame.command === 'ERROR') {
            if (typeof onError === 'function') {
              onError(frame.headers['message'] || frame.body || 'Erro STOMP');
            }
          }
        }
      });

      ws.addEventListener('error', () => {
        if (typeof onError === 'function') onError('Falha na conexão WebSocket.');
      });

      ws.addEventListener('close', () => {
        this.connected = false;
        this.subscriptions.clear();
      });
    }

    subscribe(destination, callback) {
      if (!this.connected || !this.ws || this.ws.readyState !== WebSocket.OPEN) {
        return null;
      }
      const id = `sub-${++this.subSeq}`;
      this.subscriptions.set(id, { destination, callback });
      this.ws.send(encodeFrame('SUBSCRIBE', { id, destination }));
      return id;
    }

    unsubscribe(id) {
      if (!id || !this.subscriptions.has(id)) return;
      this.subscriptions.delete(id);
      if (this.connected && this.ws && this.ws.readyState === WebSocket.OPEN) {
        this.ws.send(encodeFrame('UNSUBSCRIBE', { id }));
      }
    }

    send(destination, jsonBody) {
      if (!this.connected || !this.ws || this.ws.readyState !== WebSocket.OPEN) {
        return false;
      }
      const payload = typeof jsonBody === 'string' ? jsonBody : JSON.stringify(jsonBody);
      this.ws.send(encodeFrame('SEND', {
        destination,
        'content-type': 'application/json'
      }, payload));
      return true;
    }

    disconnect() {
      if (this.ws) {
        try {
          if (this.connected && this.ws.readyState === WebSocket.OPEN) {
            for (const id of this.subscriptions.keys()) {
              this.ws.send(encodeFrame('UNSUBSCRIBE', { id }));
            }
            this.ws.send(encodeFrame('DISCONNECT'));
          }
          this.ws.close();
        } catch (_) {
          // ignore close errors
        }
      }
      this.ws = null;
      this.connected = false;
      this.subscriptions.clear();
    }
  }

  window.MiniStompClient = MiniStompClient;
})();
