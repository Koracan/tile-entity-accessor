/**
 * @local/dsh-bea/tools — preset-scoped `mc_send_message` tool.
 *
 * The host plugin provides the `bea` service. Declaring this subentry in an
 * agent preset registers the tool only inside that preset's scope.
 */
export const name = 'bea-tools';
export const inject = ['bea'];

export const TOOL_NAME = 'mc_send_message';

const DESCRIPTION =
  'Send one or more messages to the public chat of the Minecraft server (all online players can '
  + 'see them). Use this to reply to a message whose source is Minecraft. Your final answer is not '
  + 'delivered to Minecraft on its own, so call this tool whenever players should see a reply. Put '
  + 'every message of one reply in the `text` array so a single call sends them all in order. The '
  + 'messages always go to the public Minecraft chat; there is no target parameter. Only use '
  + 'qqbot_send_message when you actually want to speak in QQ.';

function log(ctx, level, message) {
  const logger = ctx && ctx.logger;
  const method = logger && logger[level];
  if (typeof method === 'function') {
    try {
      method.call(logger, message);
    } catch {
      // Logging must never break tool registration.
    }
  }
}

/** Build the mc_send_message tool definition backed by the bea service. */
export function createMcSendMessageTool(service) {
  return {
    name: TOOL_NAME,
    description: DESCRIPTION,
    parameters: {
      type: 'object',
      properties: {
        text: {
          type: 'array',
          items: { type: 'string' },
          description:
            'Messages to broadcast to the public Minecraft chat, in order. One entry per message; '
            + 'each entry must be a non-empty string.',
        },
      },
      required: ['text'],
      additionalProperties: false,
    },
    output: {
      schema: {
        type: 'object',
        properties: {
          channel: { type: 'string' },
          count: { type: 'integer' },
          length: { type: 'integer' },
        },
        required: ['channel', 'count', 'length'],
        additionalProperties: false,
      },
      render: (_args, value) => {
        const v = value && typeof value === 'object' ? value : {};
        return [{ type: 'text', text: `已发送 ${v.count} 条消息到 Minecraft 公共聊天（共 ${v.length} 字）` }];
      },
    },
    async execute(args, _exec) {
      const input = args && typeof args === 'object' ? args : {};
      if (Object.prototype.hasOwnProperty.call(input, 'target') && input.target !== undefined) {
        throw new Error(
          'mc_send_message: `target` is not supported — messages always go to the public Minecraft chat',
        );
      }
      const { text } = input;
      // Only accept an array. Models often collapse multiple messages into one
      // string (or JSON.stringify the array), which would paste brackets into chat.
      if (typeof text === 'string') {
        const trimmed = text.trim();
        if (trimmed.startsWith('[') && trimmed.endsWith(']')) {
          throw new Error(
            'mc_send_message: `text` was given a JSON-encoded string — pass the array itself, '
            + 'not JSON.stringify(...) of it; a JSON-encoded string is rejected',
          );
        }
        throw new Error(
          'mc_send_message: `text` must be a non-empty array of strings (got a bare string)',
        );
      }
      if (!Array.isArray(text) || text.length === 0) {
        throw new Error('mc_send_message: `text` must be a non-empty array of strings');
      }
      let length = 0;
      for (const [index, message] of text.entries()) {
        if (typeof message !== 'string' || message.trim().length === 0) {
          throw new Error(`mc_send_message: \`text[${index}]\` must be a non-empty string`);
        }
        length += message.length;
      }
      try {
        await service.sendMessage([...text]);
      } catch (error) {
        const detail = error instanceof Error ? error.message : String(error);
        throw new Error(`mc_send_message: ${detail}`);
      }
      return { channel: 'minecraft', count: text.length, length };
    },
  };
}

export async function apply(ctx) {
  const get = typeof ctx.get === 'function' ? (key) => ctx.get(key) : (key) => ctx[key];
  const service = get('bea');
  if (!service || typeof service.sendMessage !== 'function') {
    log(ctx, 'warn', 'bea-tools: bea service is unavailable; mc_send_message was not registered');
    return;
  }
  const tools = get('tools');
  if (!tools || typeof tools.register !== 'function') {
    log(ctx, 'warn', 'bea-tools: tools service is unavailable; mc_send_message was not registered');
    return;
  }
  tools.register(createMcSendMessageTool(service));
  log(ctx, 'info', 'bea-tools: registered mc_send_message in this scope');
}
