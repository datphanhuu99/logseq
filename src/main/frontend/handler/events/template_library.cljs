(ns frontend.handler.events.template-library
  "Template library and document print events"
  (:require-macros [frontend.handler.events.macros :refer [defevent!]])
  (:require [frontend.components.template-library :as template-library]
            [frontend.handler.events :as events]
            [frontend.handler.paste :as paste-handler]
            [frontend.state :as state]
            [logseq.shui.ui :as shui]))

(comment events/register-event-definition!)

(defevent! :editor/open-template-library [_]
  (when-let [block (state/get-edit-block)]
    (shui/dialog-open!
     (fn []
       (template-library/picker
        (fn [md]
          (shui/dialog-close!)
          (paste-handler/paste-markdown-into-block! block md))))
     {:class "w-auto md:max-w-3xl"})))

(defevent! :page/print-document [_]
  (let [cls (.-classList js/document.documentElement)]
    (.add cls "lsq-printing")
    (js/setTimeout
     (fn []
       (js/window.print)
       (.remove cls "lsq-printing"))
     50)))
