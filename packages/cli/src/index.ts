// The library behind the openmetrics command, for scripts that check or send events themselves.

export { Api, ApiError, baseUrl, retryAfter, type ApiOptions, type SendResult } from "./api.js";
export {
  canonical,
  checkEvent,
  checkProtocol,
  flatten,
  MAX_BATCH_SIZE,
  parseEvents,
  readEvents,
  uuidv7,
  type FlatProperty,
  type Issue,
  type Json,
  type TrackingEvent,
} from "./events.js";
export { main, propertyValue, properties, EXIT_ERROR, EXIT_FAILED, EXIT_OK, type Io } from "./main.js";
export {
  checkSchemas,
  problem,
  type EventSchema,
  type PropertyDefinition,
  type PropertyType,
  type SchemaSource,
  type ValidationMode,
} from "./schemas.js";
export { generateTypes } from "./types.js";
