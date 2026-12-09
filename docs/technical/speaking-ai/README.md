# Speaking V2 backend

The public [API contract](api-contract.md), [module contract](module-contract.md), and [runtime flows](runtime-flows.md) describe authoring, learner REST, realtime commands and assessment. The original shared design contract is maintained outside this repository. The backend implements Topic profiles, immutable snapshots, opening and turns, fenced WebSocket control, conversation memory, protected audio and measured quota. Assessment finalization uses the independent handoff described in the runtime flows.

| Page | Contents |
| --- | --- |
| [Module map](module-map.md) | Source ownership and tests |
| [Runtime flows](runtime-flows.md) | Opening, streaming, settlement, billing and recovery |
| [Module contract](module-contract.md) | Dependencies and runtime settings |
| [REST and WebSocket contract](api-contract.md) | Shared wire contract and security |
| [Data model](data-model.md) | Collections, indexes, updates and retention |


Socket admission and inbound frames revalidate the originating account session. See [account lifecycle and F05 compatibility](../security/f05-user-management.md).
