package com.tomatolive.support.llm;

import com.fasterxml.jackson.databind.node.ArrayNode;

/** Functions the model may call: OpenAI-style definitions plus an executor returning JSON text. */
public interface ToolBox {

    ArrayNode definitions();

    String execute(String name, String argumentsJson);
}
