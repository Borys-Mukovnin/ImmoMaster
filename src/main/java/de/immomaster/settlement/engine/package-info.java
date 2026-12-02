/**
 * Settlement engine (F-42, spec 2.1.5): pure Java calculation without Spring or database access.
 * Inputs and outputs are records; the settlement service collects the inputs from the other
 * modules. Line coverage must stay at 90 % or more (JaCoCo rule).
 */
package de.immomaster.settlement.engine;
