/* Copyright 2009 Palm, Inc.  All rights reserved. */

ImageLoader = Foundations.Class.create(
{
	// careful, these values were tweaked with a list of 100 thumbnails
	// in mind, at 3 per row...
	defaultLoadTimeout : 0.01,
	defaultProcessChunk : 3,

	initialize : function(requestLimit, document)
	{
		this.document = document;
		this.requestLimit = requestLimit;
		this.length = 0;
		this.requests = new Array();
		this.outstandingRequests = 0;
		this.loadTimeout = null;
		this.chunkProcessedSoFar = 0;
		this.chunkCount = 0;
		this.paused = false;
	},

	pause : function()
	{
		this.paused = true;
		if (this.loadTimeout)
		{
			this.loadTimeout.stop();
			this.loadTimeout = null;
		}
		return true;
	},

	resume : function()
	{
		if (!this.paused)
			return false;

		this.paused = false;
		this._loadMore();
		return true;
	},

	load : function(url, doneCallback, errorCallback, cancelledCallback)
	{
		var image = this.document.createElement('img');
		image.onload = this._imageDone.bind(this, image, doneCallback);
		image.onabort = this._imageDone.bind(this, url, errorCallback);
		image.onerror = this._imageDone.bind(this, url, errorCallback);

		var request =
		{
			url : url,
			image : image,
			cancelled : cancelledCallback
		};


		this.requests.push(request);
		/*
		if ( > this.requestLimit)
		{
			var deletedRequest = this.requests.shift();
			this._dropRequest(deletedRequest);
		}
		*/
		
		this._loadMore();
	},

	dropRequests : function()
	{
		while (true)
		{
			var request = this.requests.shift();
			if (!this._dropRequest(request))
			{
				break;
			}
		}
	},

	_dropRequest : function(request)
	{
		if (!request)
			return false;

		request.image.onload = null;
		request.image.onabort = null;
		request.image.onerror = null;

		if (request.cancelled)
		{
			request.cancelled();
		}
		return true;
	},

	_imageDone : function(image, callback, event)
	{
		this.outstandingRequests--;
		if (callback)
		{
			callback(image);
		}

		if (this.outstandingRequests == 0 && this.requests.size() > 0)
		{
			this._loadMore();
		}
	},

	_handleLoadTimeout : function()
	{
		if (this.paused)
		{
			if (this.loadTimeout)
			{
				this.loadTimeout.stop();
				this.loadTimeout = null;
			}
			return;
		}

		for (var i = 0; i < this.defaultProcessChunk; i++)
		{
			var toBeLoaded = this.requests.shift();
			if (toBeLoaded)
			{
				toBeLoaded.image.src = toBeLoaded.url;
				this.outstandingRequests++;
			}
			else
			{
				if (this.loadTimeout)
				{
					this.loadTimeout.stop();
					this.loadTimeout = null;
				}
				break;
			}
		}
	},

	_loadMore : function(delay)
	{
		if (!this.loadTimeout)
		{
			// process some right away to get going.
			this.loadTimeout = new PeriodicalExecuter(
					this._handleLoadTimeout.bind(this),
					delay || this.defaultLoadTimeout);
		}
	},
});

