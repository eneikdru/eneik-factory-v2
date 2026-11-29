# Project Brief

## Customer Job

The client's own entries, quoted verbatim and in the client's own language. This file is
maintained by the factory from the wishlist and must not be edited by hand or translated -
it is the referent every later artifact is checked against.

1. Создать новую версию автономной производственной системы Фабрика 2.0 (eneik-factory-v2): улучшить логику оркестрации, работу многоворкерного пула LOCAL_AGY и систему взвешенных паттернов. Все 86 онтологических сущностей должны быть полностью обезличены и закодированы номерами ENT-001..ENT-086 со слотами SLOT-00..SLOT-12 (нулевая утечка реальных имён в код, промпты, логи и контекст; контроль слепым SHA-256 заслоном entity_leak_guard.py). Реализовать трёхуровневую систему весов: современные сущности T3 (базовый вес 5.0, потолок 8.0) имеют решающий приоритет над переходным слоем T2 (2.5, потолок 4.0) и базовым классическим полом T1 (1.0, жёсткий потолок 1.5). Добавить тестирование и Shadow A/B-полигон для проверки качества воркеров, ранжирования памяти Memorilla (K=16) по effective_weight и автоматической калибровки весов.

---

Entries: 1. Anything this product claims - a page
heading, a filter, a capability - must trace to one of them or to a declared route.
