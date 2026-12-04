/* Copyright 2009 Palm, Inc.  All rights reserved. */

var AudioRenderQueue = Foundations.Class.create({
	
	/**
	* renderItemCallback (item, finishedCallback)
	*/
	initialize: function(assistant, scroller, renderItemCallback){
		this.assistant = assistant;
		this.scroller = scroller;
		this.clearRenderQueue();
		this.pauseRendering();
		this.renderItemCallback = renderItemCallback;
		
		this.debugCount = 0;

	},
	
	handleActivate: function(){
		
		this.listenForScrollerEvents(this.assistant, this.scroller, this.pauseRendering.bind(this), this.resumeRendering.bind(this));
		this.resumeRendering();
		
	},
	
	handleDeactivate: function(){
		this.pauseRendering();
		this.stopListeningForScrollerEvents(this.assistant, this.scroller, this);
	},
	
	handleRefresh: function(){
		this.clearRenderQueue();
	},
	
	clearRenderQueue: function(){
		this.itemsArray = new Array();
		
	},
	
	setQueueEmptyCallback: function(queueEmptyCalback){
		this.queueEmptyCalback = queueEmptyCalback;
	},
	
	pauseRendering: function(){
		this.renderingIsPaused = true;
	},
	
	
	resumeRendering: function(){
		
		var wasPaused = this.renderingIsPaused;
		this.renderingIsPaused = false;
		if (!this.queueRunning)
			this._processRenderQueue();

	},
	
	queueItem: function(item){
		this.itemsArray.push(item);
		
		if (this.itemsArray.length == 1)
			this._processRenderQueue();
		
	},
	
	queueItemFront: function(item){
		item.important = true;
		this.itemsArray.unshift(item);
		
		
		this._processRenderQueue(true);
	},
	
	_processRenderQueue: function(force){
		if (this.queueRunning == true){
			return;
		}
		
		// no more items to process
		if (this.itemsArray.length == 0){
			this.queueRunning = false;
				
			if (this.queueEmptyCalback)
				this.queueEmptyCalback();
			return;
		}
		
		var renderData = this.itemsArray.shift();
		
		// if the rendering is paused, try again later
		if (renderData.important || !this.renderingIsPaused){
			this.queueRunning = true;			
			this.renderItemCallback(renderData, function(){
				this.queueRunning = false;
				this._processRenderQueue ();
			}.bind(this));

		} else {				
			// put the data back, it will get its turn
			this.itemsArray.unshift(renderData);
			
			this.queueRunning = false;
		}
		
	},
	
	listenForScrollerEvents: function(scene, scroller, onScrollBegin, onScrollEnd)
	{	

		scene.addAsScrollListener = function(event)
		{
			event.scroller.addListener(this);
			onScrollBegin();
		}.bind(scene);

		scene.moved = function(done, position)
		{
			if (!done)
			{
				return;
			}
				
			onScrollEnd();
		}.bind(scene);

		scroller.addEventListener(Mojo.Event.scrollStarting,
						scene.addAsScrollListener, false);
	},

	stopListeningForScrollerEvents: function(scene, scroller)
	{
		scroller.removeEventListener(Mojo.Event.scrollStarting,
							scene.addAsScrollListener);
	},


});